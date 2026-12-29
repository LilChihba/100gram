package org.telegram.messenger.hundredgram;

import android.content.Context;
import org.telegram.messenger.hundredgram.PluginExtensions.Setting;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data-only local plug-in store, deliberately independent of Telegram messages/accounts.
 * Instances coordinate across threads and processes. A single bounded snapshot is
 * replaced by a same-directory rename after fsync. Call disk methods on an I/O thread.
 */
public final class PluginStore {
    public static final int MAX_BYTES = 64 * 1024;
    public static final int MAX_PLUGINS = 32;
    public static final int MAX_TOTAL_BYTES = 256 * 1024;
    private static final int MAGIC = 0x48473100; // HG1 + format revision 0
    private static final int MAGIC_SETTINGS = 0x48473101;
    private static final int SHA_LEN = 32;
    private static final Object PROCESS_LOCK = new Object();
    private final File directory;

    public PluginStore(Context context) {
        this(noBackupDir(context));
    }

    private static File noBackupDir(Context context) {
        File root = context.getNoBackupFilesDir();
        if (root == null) throw new IllegalStateException("Private storage unavailable");
        return new File(root, "hundredgram-plugins-v1");
    }

    // Package-private host test entry: same parser, wire format, locking and filesystem code.
    PluginStore(File directory) { this.directory = directory; }

    public static final class Card {
        public final String title;
        public final String text;
        Card(String title, String text) { this.title = title; this.text = text; }
    }

    /** Legacy version N and the string "N.0.0" represent the same release. */
    public static final class Version implements Comparable<Version> {
        public final int major, minor, patch;

        Version(int major, int minor, int patch) {
            this.major = major;
            this.minor = minor;
            this.patch = patch;
        }

        @Override public int compareTo(Version other) {
            if (major != other.major) return Integer.compare(major, other.major);
            if (minor != other.minor) return Integer.compare(minor, other.minor);
            return Integer.compare(patch, other.patch);
        }

        @Override public boolean equals(Object other) {
            return other instanceof Version && compareTo((Version) other) == 0;
        }

        @Override public int hashCode() {
            return (major * 31 + minor) * 31 + patch;
        }

        @Override public String toString() {
            return major + "." + minor + "." + patch;
        }
    }

    public static final class Spec {
        public final String id, name, description, digest, author;
        public final Version version;
        private final byte[] iconPng;
        public final boolean enabled;
        public final List<Card> cards, snippets;
        public final List<String> capabilities;
        public final List<Setting> settings;
        public final Map<String,Map<String,String>> extensions;
        Spec(String id, String name, Version version, String author, byte[] iconPng, String description, String digest,
             boolean enabled, List<Card> cards, List<Card> snippets, List<String> capabilities,
             Map<String,Map<String,String>> extensions, List<Setting> settings) {
            this.id = id;
            this.name = name;
            this.version = version;
            this.author = author;
            this.iconPng = iconPng;
            this.extensions = extensions;
            this.settings = settings;
            this.description = description;
            this.digest = digest;
            this.enabled = enabled;
            this.cards = cards;
            this.snippets = snippets;
            this.capabilities = capabilities;
        }
        public boolean hasIcon() { return iconPng != null; }

        public byte[] iconPng() {
            return iconPng == null ? null : iconPng.clone();
        }

        Spec withEnabled(boolean value) {
            return new Spec(id, name, version, author, iconPng, description, digest, value, cards, snippets, capabilities, extensions, settings);
        }

        Spec configured(boolean enabled, Map<Setting,Integer> values) throws IOException {
            if (values.size() != settings.size()) throw new IOException("Unexpected plugin settings");
            Map<String,Map<String,String>> options = new LinkedHashMap<>(extensions);
            for (Setting setting : settings) setting.apply(options, values.get(setting));
            return new Spec(id, name, version, author, iconPng, description, digest, enabled, cards, snippets, capabilities,
                    Collections.unmodifiableMap(options), settings);
        }
    }

    public Spec preview(byte[] data) throws IOException {
        return parse(copyBounded(data));
    }

    public void install(byte[] data) throws IOException {
        final byte[] bytes = copyBounded(data);
        final Spec next = parse(bytes);
        locked(() -> {
            LinkedHashMap<String, Entry> entries = readEntries();
            Entry old = entries.get(next.id);
            if (old != null && next.version.compareTo(old.spec.version) <= 0) {
                throw new IOException("An update must have a higher version");
            }
            // Every install, including an update, needs a fresh manual enable.
            entries.put(next.id, new Entry(next, bytes));
            save(entries);
            return null;
        });
    }

    public List<Spec> list() {
        try {
            return locked(() -> {
                ArrayList<Spec> result = new ArrayList<>();
                for (Entry entry : readEntries().values()) result.add(entry.spec);
                return Collections.unmodifiableList(result);
            });
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the private plug-in store", e);
        }
    }

    public void setEnabled(String id, boolean enabled) throws IOException {
        locked(() -> {
            LinkedHashMap<String, Entry> entries = readEntries();
            Entry entry = entries.get(id);
            if (entry == null) throw new IOException("Plug-in is not installed");
            if (entry.spec.enabled != enabled) {
                entries.put(id, new Entry(entry.spec.withEnabled(enabled), entry.bytes));
                save(entries);
            }
            return null;
        });
    }

    /** Keep the imported bytes and fingerprint intact. A replacement must be reviewed again. */
    public void configure(Spec expected, boolean enabled, Map<Setting,Integer> values) throws IOException {
        locked(() -> {
            LinkedHashMap<String, Entry> entries = readEntries();
            Entry entry = entries.get(expected.id);
            if (entry == null || !entry.spec.digest.equals(expected.digest)) throw new IOException("Plugin changed");
            entries.put(expected.id, new Entry(entry.spec.configured(enabled, values), entry.bytes));
            save(entries);
            return null;
        });
    }

    public void remove(String id) throws IOException {
        locked(() -> {
            LinkedHashMap<String, Entry> entries = readEntries();
            if (entries.remove(id) == null) throw new IOException("Plug-in is not installed");
            save(entries);
            return null;
        });
    }

    public boolean isSafeMode() {
        try {
            return locked(() -> new File(directory, "paused").exists());
        } catch (IOException e) {
            return true;
        }
    }

    /** Separately persisted so faulty plug-ins or invalid store bytes cannot prevent a pause. */
    public void setSafeMode(boolean enabled) {
        try {
            locked(() -> {
                File flag = new File(directory, "paused");
                if (enabled && !flag.exists() && !flag.createNewFile()) throw new IOException("Pause failed");
                if (!enabled && flag.exists() && !flag.delete()) throw new IOException("Resume failed");
                return null;
            });
        } catch (IOException e) {
            throw new IllegalStateException("Cannot change plug-in safe mode", e);
        }
    }

    /** One coherent, fail-closed snapshot. Always read off the UI thread. */
    public List<Spec> activeExtensions() {
        try {
            return locked(() -> {
                if (new File(directory, "paused").exists()) return Collections.emptyList();
                List<Spec> result = new ArrayList<>();
                for (Entry entry : readEntries().values()) {
                    Spec spec = entry.spec;
                    if (spec.enabled && !spec.extensions.isEmpty()) result.add(spec);
                }
                return Collections.unmodifiableList(result);
            });
        } catch (IOException unavailable) {
            return Collections.emptyList();
        }
    }

    /** Both dispatch APIs return only local plain text. They have no chat/session handle. */
    public List<Card> activeCards() { return activeItems(false); }
    public List<Card> activeSnippets() { return activeItems(true); }

    private List<Card> activeItems(boolean snippets) {
        try {
            return locked(() -> {
                if (new File(directory, "paused").exists()) return Collections.emptyList();
                ArrayList<Card> cards = new ArrayList<>();
                for (Entry entry : readEntries().values()) {
                    if (entry.spec.enabled) cards.addAll(snippets ? entry.spec.snippets : entry.spec.cards);
                }
                return Collections.unmodifiableList(cards);
            });
        } catch (IOException e) {
            return Collections.emptyList(); // fail closed; never render a partial registry
        }
    }

    private static final class Entry {
        final Spec spec;
        final byte[] bytes;
        Entry(Spec spec, byte[] bytes) { this.spec = spec; this.bytes = bytes; }
    }

    private interface IO<T> { T run() throws IOException; }

    private <T> T locked(IO<T> action) throws IOException {
        synchronized (PROCESS_LOCK) {
            if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new IOException("Private storage unavailable");
            }
            try (RandomAccessFile file = new RandomAccessFile(new File(directory, "lock"), "rw");
                 FileLock lock = file.getChannel().lock()) {
                return action.run();
            }
        }
    }

    private LinkedHashMap<String, Entry> readEntries() throws IOException {
        File db = new File(directory, "plugins");
        LinkedHashMap<String, Entry> result = new LinkedHashMap<>();
        if (!db.exists()) return result;
        if (db.length() > MAX_TOTAL_BYTES + 8L + MAX_PLUGINS * (5 + SHA_LEN + 2 * Setting.values().length)) {
            throw new IOException("Registry is oversized");
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(db)))) {
            int magic = in.readInt();
            if (magic != MAGIC && magic != MAGIC_SETTINGS) throw new IOException("Unknown registry format");
            int count = in.readInt();
            if (count < 0 || count > MAX_PLUGINS) throw new IOException("Invalid entry count");
            int bytesUsed = 0;
            for (int i = 0; i < count; i++) {
                int enabled = in.readUnsignedByte(), length = in.readInt();
                if (enabled > 1 || length < 1 || length > MAX_BYTES || length > MAX_TOTAL_BYTES - bytesUsed) {
                    throw new IOException("Invalid entry header");
                }
                bytesUsed += length;
                byte[] expected = new byte[SHA_LEN];
                in.readFully(expected);
                byte[] content = new byte[length];
                in.readFully(content);
                byte[] sha = digest(content);
                if (!MessageDigest.isEqual(expected, sha)) throw new IOException("Entry digest mismatch");
                Spec spec = PluginDocument.parse(content, hex(sha), enabled == 1);
                if (magic == MAGIC_SETTINGS && !spec.settings.isEmpty()) {
                    EnumMap<Setting,Integer> values = new EnumMap<>(Setting.class);
                    for (Setting setting : spec.settings) values.put(setting, in.readUnsignedShort());
                    spec = spec.configured(spec.enabled, values);
                }
                if (result.put(spec.id, new Entry(spec, content)) != null) {
                    throw new IOException("Duplicate registry id");
                }
            }
            if (in.read() != -1) throw new IOException("Trailing registry data");
        }
        return result;
    }

    private void save(LinkedHashMap<String, Entry> entries) throws IOException {
        if (entries.size() > MAX_PLUGINS) throw new IOException("Too many installed plug-ins");
        int total = 0;
        boolean hasSettings = false;
        for (Entry entry : entries.values()) {
            total += entry.bytes.length;
            hasSettings |= !entry.spec.settings.isEmpty();
        }
        if (total > MAX_TOTAL_BYTES) throw new IOException("Local plug-in storage limit reached");
        // Protected by PROCESS_LOCK plus file lock. A fixed staging file avoids accumulating
        // orphan temp files after process deaths. Staging is never read as committed state.
        File staged = new File(directory, "plugins.next");
        try {
            try (FileOutputStream stream = new FileOutputStream(staged);
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream))) {
                out.writeInt(hasSettings ? MAGIC_SETTINGS : MAGIC);
                out.writeInt(entries.size());
                for (Entry entry : entries.values()) {
                    out.writeByte(entry.spec.enabled ? 1 : 0);
                    out.writeInt(entry.bytes.length);
                    out.write(digest(entry.bytes));
                    out.write(entry.bytes);
                    // The validated document fixes the count and order of local values.
                    for (Setting setting : entry.spec.settings) out.writeShort(setting.value(entry.spec.extensions));
                }
                out.flush();
                stream.getFD().sync();
            }
            // Android private internal storage is POSIX: replaces the old file atomically.
            if (!staged.renameTo(new File(directory, "plugins"))) throw new IOException("Could not commit registry");
        } finally {
            if (staged.exists()) staged.delete();
        }
    }

    private static byte[] copyBounded(byte[] data) throws IOException {
        if (data == null || data.length == 0 || data.length > MAX_BYTES) {
            throw new IOException("Invalid plug-in size");
        }
        return data.clone();
    }

    private static Spec parse(byte[] bytes) throws IOException {
        return PluginDocument.parse(bytes, hex(digest(bytes)), false);
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e); // required on Android
        }
    }

    private static String hex(byte[] bytes) {
        final char[] alphabet = "0123456789abcdef".toCharArray(), result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[2 * i] = alphabet[(bytes[i] & 255) >>> 4];
            result[2 * i + 1] = alphabet[bytes[i] & 15];
        }
        return new String(result);
    }
}
