package org.telegram.messenger.hundredgram;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

public final class PluginStoreTest {
    private static int assertions;
    private static final String CARD = "{\"title\":\"Добро пожаловать\",\"text\":\"Привет, 100gram!\"}";
    private static final String CARD_LIST = "[" + CARD + "]";
    private static String doc(String id, int version) {
        return "{\"schemaVersion\":1,\"version\":" + version + ",\"id\":\"" + id
                + "\",\"capabilities\":[\"ui.card\"],\"name\":\"Demo 🧩\",\"description\":\"Some info\",\"cards\":" + CARD_LIST + "}";
    }
    private static String snippets(String id) {
        return doc(id, 1).replace("ui.card", "draft.snippet").replace("\"cards\":", "\"snippets\":");
    }
    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static void check(boolean b) {
        if (!b) throw new AssertionError("Check " + (assertions + 1));
        assertions++;
    }
    interface Checked { void run() throws Exception; }
    private static void rejects(Checked op) throws Exception {
        try { op.run(); } catch (IOException expected) { assertions++; return; }
        throw new AssertionError("Expected validation refusal at check " + (assertions + 1));
    }
    private static void rejectsString(PluginStore store, String input) throws Exception {
        rejects(() -> store.preview(utf8(input)));
    }
    private static String repeat(String value, int n) {
        StringBuilder s = new StringBuilder();
        while (n-- > 0) s.append(value);
        return s.toString();
    }

    private static void schema(PluginStore store) throws Exception {
        String good = doc("demo.app", 1), shortId = "\"demo.app\"";
        PluginStore.Spec p = store.preview(utf8(good));
        check(p.id.equals("demo.app") && p.name.equals("Demo 🧩") && p.version == 1 && !p.enabled);
        check(p.capabilities.equals(Arrays.asList("ui.card")) && p.snippets.isEmpty());
        check(p.cards.size() == 1 && p.cards.get(0).text.equals("Привет, 100gram!"));
        check(p.digest.matches("[0-9a-f]{64}"));
        check(!store.preview(utf8(good + " ")).digest.equals(p.digest)); // original bytes, not canonicalized
        for (String id : new String[]{"a", "ab", "ABC", "../id", " x ", "вася", repeat("z", 65)}) {
            rejectsString(store, good.replace(shortId, "\"" + id + "\""));
        }
        check(store.preview(utf8(good.replace(shortId, "\"" + repeat("x", 64) + "\""))).id.length() == 64);
        for (String n : new String[]{"0", "-1", "01", "2147483648", "1.0", "1e2", "\"1\"", "null"}) {
            rejectsString(store, good.replace("\"version\":1", "\"version\":" + n));
        }
        check(store.preview(utf8(doc("demo.app", Integer.MAX_VALUE))).version == Integer.MAX_VALUE);
        rejectsString(store, good.replace("\"schemaVersion\":1", "\"schemaVersion\":2"));
        rejectsString(store, good.replace("\"schemaVersion\":1,", ""));
        rejectsString(store, good.replace("\"cards\":" + CARD_LIST, "\"unrecognized\":[]"));
        rejectsString(store, good.replace("\"id\":", "\"id\":\"other\",\"id\":"));
        rejectsString(store, good.replace("\"name\":", "\"n\\u0061me\":\"other\",\"name\":"));
        rejectsString(store, good.replace("\"title\":", "\"title\":\"other\",\"title\":"));
        rejectsString(store, good.replace("\"title\":", "\"extra\":1,\"title\":"));
        rejectsString(store, good.replace(",\"description\":\"Some info\"", ""));
        rejectsString(store, good.replace("ui.card", "other.permission"));
        rejectsString(store, good.replace("[\"ui.card\"]", "[]"));
        rejectsString(store, good.replace("[\"ui.card\"]", "[\"ui.card\",\"ui.card\"]"));
        rejectsString(store, good.replace("[\"ui.card\"]", "[\"draft.snippet\"]"));
        rejectsString(store, good.replace(CARD_LIST, "[]"));
        rejectsString(store, good.replace(CARD_LIST, "[null]"));
        rejectsString(store, good.replace(CARD_LIST, "[" + repeat(CARD + ",", 8) + CARD + "]"));
        String mixed = good.replace("[\"ui.card\"]", "[\"draft.snippet\",\"ui.card\"]").replace("\"cards\":", "\"snippets\":" + CARD_LIST + ",\"cards\":");
        check(store.preview(utf8(mixed)).snippets.size() == 1);
        rejectsString(store, mixed.replace("\"snippets\":" + CARD_LIST, "\"snippets\":[" + repeat(CARD + ",", 7) + CARD + "]"));
        rejectsString(store, good.replace("Some info", ""));
        rejectsString(store, good.replace("Some info", "  "));
        rejectsString(store, good.replace("Some info", repeat("s", 513)));
        rejectsString(store, good.replace("Demo 🧩", repeat("s", 81)));
        rejectsString(store, good.replace("Добро пожаловать", repeat("s", 81)));
        rejectsString(store, good.replace("Привет, 100gram!", repeat("s", 2049)));
        rejectsString(store, good.replace("Demo 🧩", "title\\nmore"));
        rejectsString(store, good.replace("Demo 🧩", "hidden\\u202e"));
        rejectsString(store, good.replace("Demo 🧩", "\\udc00"));
        rejectsString(store, good.replace("Some info", "\\ud800!"));
        rejectsString(store, good.replace("Some info", "a\\u0000b"));
        rejectsString(store, good.replace("Some info", "a\nb"));
        check(store.preview(utf8(good.replace("Some info", "one\\ntwo\\t🙂"))).description.equals("one\ntwo\t🙂"));
        check(store.preview(utf8(good.replace("Some info", "\\uD83E\\uDDE9"))).description.equals("🧩"));
        rejectsString(store, good + "{}");
        rejectsString(store, "\ufeff" + good);
        rejectsString(store, good.replace("]}", "],}"));
        rejectsString(store, good.replace("Some info", "x\\uFF7g"));
        rejects(() -> store.preview(new byte[]{(byte)0xFF}));
        rejects(() -> store.preview(null));
        rejects(() -> store.preview(new byte[0]));
        byte[] exact = Arrays.copyOf(utf8(good), PluginStore.MAX_BYTES);
        Arrays.fill(exact, utf8(good).length, exact.length, (byte)' ');
        check(store.preview(exact).version == 1);
        rejects(() -> store.preview(Arrays.copyOf(exact, exact.length + 1)));
    }

    private static void lifecycle(File dir) throws Exception {
        PluginStore s = new PluginStore(dir);
        byte[] original = utf8(doc("local.demo", 1));
        s.install(original);
        Arrays.fill(original, (byte)0); // store doesn't retain caller's mutable bytes
        check(s.list().size() == 1 && s.activeCards().isEmpty());
        s.setEnabled("local.demo", true);
        check(s.activeCards().size() == 1 && s.activeSnippets().isEmpty());
        PluginStore reopened = new PluginStore(dir);
        check(reopened.activeCards().size() == 1 && reopened.list().get(0).enabled);
        rejects(() -> reopened.install(utf8(doc("local.demo", 1))));
        check(reopened.activeCards().size() == 1);
        reopened.setSafeMode(true);
        check(s.isSafeMode() && s.activeCards().isEmpty());
        s.setSafeMode(false);
        check(!reopened.isSafeMode() && reopened.activeCards().size() == 1);
        s.install(utf8(doc("local.demo", 3)));
        check(!reopened.list().get(0).enabled && reopened.activeCards().isEmpty());
        rejects(() -> reopened.install(utf8(doc("local.demo", 2))));
        s.install(utf8(snippets("draft.demo")));
        check(s.activeSnippets().isEmpty());
        s.setEnabled("draft.demo", true);
        check(s.activeSnippets().size() == 1 && s.activeCards().isEmpty());
        s.setSafeMode(true);
        check(s.activeSnippets().isEmpty());
        s.setSafeMode(false);
        s.remove("draft.demo");
        check(s.activeSnippets().isEmpty());
        s.remove("local.demo");
        check(reopened.list().isEmpty());
        rejects(() -> s.setEnabled("unknown", true));
        rejects(() -> s.remove("unknown"));
    }

    private static void storage(Path base) throws Exception {
        PluginStore s = new PluginStore(base.resolve("count").toFile());
        for (int i = 0; i < PluginStore.MAX_PLUGINS; i++) s.install(utf8(doc("p" + (100 + i), 1)));
        check(s.list().size() == PluginStore.MAX_PLUGINS);
        rejects(() -> s.install(utf8(doc("one.more", 1))));
        s.install(utf8(doc("p100", 2)));
        check(s.list().get(0).version == 2);
        PluginStore large = new PluginStore(base.resolve("bytes").toFile());
        for (int i = 0; i < PluginStore.MAX_TOTAL_BYTES / PluginStore.MAX_BYTES; i++) {
            byte[] raw = utf8(doc("q" + (100 + i), 1)), bytes = Arrays.copyOf(raw, PluginStore.MAX_BYTES);
            Arrays.fill(bytes, raw.length, bytes.length, (byte)' ');
            large.install(bytes);
        }
        rejects(() -> large.install(utf8(doc("new.pkg", 1))));
        Path corrupted = base.resolve("corrupt");
        PluginStore bad = new PluginStore(corrupted.toFile());
        bad.install(utf8(doc("foo", 1)));
        bad.setEnabled("foo", true);
        Files.write(corrupted.resolve("plugins.next"), utf8("unfinished write"));
        check(bad.activeCards().size() == 1);
        byte[] file = Files.readAllBytes(corrupted.resolve("plugins"));
        file[file.length - 1] ^= 1;
        Files.write(corrupted.resolve("plugins"), file);
        check(bad.activeCards().isEmpty());
        rejects(() -> bad.install(utf8(doc("bar", 1))));
        bad.setSafeMode(true);
        check(bad.isSafeMode());
    }

    private static void concurrency(File dir) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        for (int i = 0; i < 8; i++) {
            final int index = i;
            Thread t = new Thread(() -> {
                try {
                    start.await();
                    PluginStore s = new PluginStore(dir);
                    String id = "parallel." + index;
                    s.install(utf8(doc(id, 1)));
                    s.setEnabled(id, true);
                } catch (Throwable ex) { error.compareAndSet(null, ex); }
            });
            t.start();
            workers.add(t);
        }
        start.countDown();
        for (Thread t : workers) t.join();
        if (error.get() != null) throw new AssertionError(error.get());
        check(new PluginStore(dir).activeCards().size() == 8);
    }

    public static void main(String[] args) throws Exception {
        Path base = new File(args[0]).toPath();
        schema(new PluginStore(base.resolve("parse").toFile()));
        lifecycle(base.resolve("lifecycle").toFile());
        storage(base);
        concurrency(base.resolve("threads").toFile());
        System.out.println("100gram core: " + assertions + " checks passed");
    }
}
