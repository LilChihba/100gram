package org.telegram.messenger.hundredgram;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.CookieHandler;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/**
 * Downloads one candidate manifest for preview. No callbacks into Telegram, no storage,
 * and no plug-in execution. The caller must parse it, preview its capabilities, and obtain
 * approval before installation. Only public, immutable-or-mutable GitHub file links are
 * supported. A commit permalink is preferable to a moving branch.
 */
public final class PluginDownload {
    public static final int MAX_BYTES = 64 * 1024;
    private static final String RAW = "raw.githubusercontent.com";
    private static final int CONNECT_MS = 5000;
    private static final int READ_MS = 5000;
    private static final long TOTAL_NS = TimeUnit.SECONDS.toNanos(20);

    private PluginDownload() {}

    /** Blocking: call on a worker thread. */
    public static byte[] fetch(String url) throws IOException {
        final URL target = canonical(url);
        // HttpsURLConnection can consult a global CookieHandler. Never share cookies
        // installed by another component, and never replace process-wide network settings.
        if (CookieHandler.getDefault() != null) {
            throw new IOException("Cannot import anonymously in this network configuration; use a local file.");
        }
        final HttpsURLConnection conn = (HttpsURLConnection) target.openConnection();
        return receive(conn);
    }

    static URL canonical(String input) throws IOException {
        if (input == null || input.length() > 4096) throw invalidLink();
        try {
            URI uri = new URI(input.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) throw invalidLink();
            // Compare the entire authority, not a suffix. This also excludes credentials,
            // explicit ports, escaped host names, literals and trailing dots.
            String authority = uri.getRawAuthority();
            boolean blob = "github.com".equalsIgnoreCase(authority);
            if (!blob && !RAW.equalsIgnoreCase(authority)) throw invalidLink();
            String path = uri.getRawPath();
            if (path == null || !path.startsWith("/")) throw invalidLink();
            String[] parts = path.substring(1).split("/", -1);
            if (parts.length < (blob ? 5 : 4) || parts.length > 64) throw invalidLink();
            if (!parts[0].matches("[A-Za-z0-9-]{1,39}")
                    || !parts[1].matches("[A-Za-z0-9._-]{1,100}")
                    || (blob && !"blob".equals(parts[2]))) throw invalidLink();

            StringBuilder normalized = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (blob && i == 2) continue;
                // Decode exactly once and rebuild from an allowlist; encoded separators,
                // traversal segments, hidden controls, and nested escapes are not paths.
                String s = new URI("/" + parts[i]).getPath().substring(1);
                if (s.isEmpty() || s.length() > 255 || ".".equals(s) || "..".equals(s)) throw invalidLink();
                for (int n = 0; n < s.length();) {
                    int c = s.codePointAt(n);
                    if (!Character.isLetterOrDigit(c) && Character.getType(c) != Character.NON_SPACING_MARK
                            && "._~-+() ".indexOf(c) < 0) throw invalidLink();
                    n += Character.charCount(c);
                }
                normalized.append('/').append(s);
            }
            return new URL(new URI("https", RAW, normalized.toString(), null).toASCIIString());
        } catch (URISyntaxException e) {
            throw invalidLink();
        }
    }

    private static IOException invalidLink() {
        return new IOException("Use a public HTTPS GitHub file link without parameters, or choose a local file.");
    }

    // Package-private seam for transport tests (no user-configurable host or TLS policy).
    static byte[] receive(HttpsURLConnection conn) throws IOException {
        long start = System.nanoTime();
        try {
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_MS);
            conn.setReadTimeout(READ_MS);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setAllowUserInteraction(false);
            conn.setRequestProperty("Accept", "application/json, text/plain, application/octet-stream");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Cache-Control", "no-store");
            conn.setRequestProperty("User-Agent", "100gram-PluginPreview/1");
            if (conn.getResponseCode() != 200) {
                throw new IOException("Public plug-in file unavailable (HTTP " + conn.getResponseCode() + ").");
            }
            String encoding = conn.getHeaderField("Content-Encoding");
            if (encoding != null && !"identity".equalsIgnoreCase(encoding.trim())) {
                throw new IOException("Compressed plug-in responses are not supported.");
            }
            int expected = -1;
            String length = conn.getHeaderField("Content-Length");
            if (length != null) {
                String digits = length.trim();
                if (!digits.matches("[0-9]{1,19}")) throw new IOException("Invalid response length.");
                try {
                    long count = Long.parseLong(digits);
                    if (count > MAX_BYTES) throw tooLarge();
                    expected = (int) count;
                } catch (NumberFormatException e) {
                    throw tooLarge();
                }
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(expected > 0 ? expected : 1024);
                byte[] buffer = new byte[4096];
                for (;;) {
                    if (Thread.currentThread().isInterrupted() || System.nanoTime() - start > TOTAL_NS) {
                        throw new IOException("Import cancelled or timed out.");
                    }
                    int n = in.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - out.size() + 1));
                    if (n < 0) break;
                    if (n == 0) throw new IOException("Empty network read.");
                    if (n > MAX_BYTES - out.size()) throw tooLarge();
                    out.write(buffer, 0, n);
                }
                if (out.size() == 0 || (expected >= 0 && out.size() != expected)) {
                    throw new IOException("Empty or incomplete plug-in file.");
                }
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static IOException tooLarge() {
        return new IOException("Plug-in exceeds the 64 KiB limit.");
    }
}
