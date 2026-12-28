package org.telegram.messenger.hundredgram;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.cert.Certificate;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;

/** Plain host tests for the exact URL parser and response reader used on Android. */
public final class PluginDownloadTest {
    private static int cases;
    private interface Checked { void run() throws Exception; }
    private static void yes(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
        cases++;
    }
    private static void rejected(Checked operation) throws Exception {
        try {
            operation.run();
        } catch (IOException expected) {
            cases++;
            return;
        }
        throw new AssertionError("Expected IOException");
    }

    private static final String RAW = "https://raw.githubusercontent.com";
    private static final String BLOB = "https://github.com";
    private static class Response extends HttpsURLConnection {
        final byte[] payload;
        final int status;
        final String length, encoding;
        boolean disconnected, opened, closed;
        Response(int status, String length, String encoding, byte[] payload) throws Exception {
            super(new URL(RAW + "/sample/repo/main/demo.100gram"));
            this.status = status; this.length = length; this.encoding = encoding; this.payload = payload;
        }
        @Override public int getResponseCode() { return status; }
        @Override public String getHeaderField(String name) {
            return "Content-Length".equalsIgnoreCase(name) ? length :
                    ("Content-Encoding".equalsIgnoreCase(name) ? encoding : null);
        }
        @Override public InputStream getInputStream() {
            opened = true;
            return new ByteArrayInputStream(payload) {
                @Override public void close() throws IOException { closed = true; super.close(); }
            };
        }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
        @Override public String getCipherSuite() { return ""; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
    }

    public static void main(String[] args) throws Exception {
        String path = "/sample/repo/main/examples/Demo.100gram";
        String canonical = RAW + path;
        yes(PluginDownload.canonical(canonical).toExternalForm().equals(canonical), "raw permalink");
        yes(PluginDownload.canonical(BLOB + "/sample/repo/blob/main/examples/Demo.100gram").toString().equals(canonical), "normal blob");
        yes(PluginDownload.canonical("HTTPS://GITHUB.COM/sample/repo/blob/release/v1/sample.100gram").toString()
                .equals(RAW + "/sample/repo/release/v1/sample.100gram"), "preserve branch or path components");
        yes(PluginDownload.canonical(RAW + "/sample/repo/main/%D1%82%20x.100gram").toString()
                .equals(RAW + "/sample/repo/main/%D1%82%20x.100gram"), "non-Latin filename");
        yes(PluginDownload.canonical(" " + canonical + " ").toString().equals(canonical), "trim pasted link");
        for (String invalid : new String[]{null, "", BLOB, RAW + "/a/b/main", "http://github.com/sample/repo/blob/main/sample.100gram",
                "https://example.com/a/b/main/demo.100gram", RAW + ":443" + path, RAW + path + "?raw=1",
                RAW + path + "#section", RAW + "/a/../main/x", RAW + "/a/b/main//x", BLOB + "/a/b/tree/main/x",
                "https://name@raw.githubusercontent.com/a/b/main/x", RAW + "/a/b/main/%2F/x",
                RAW + "/a/b/main/%25/x", RAW + "/a/b/main/%2E%2E/x", RAW + "/a/b/main/x%23a",
                RAW + "/a/b/main/file%00x", RAW + "/a/b/main/", BLOB + "/a/b/blob/main",
                RAW + "/a/b/main/" + new String(new char[4097]).replace('\0','a')}) {
            rejected(() -> PluginDownload.canonical(invalid));
        }
        byte[] content = "{\"schemaVersion\":1}".getBytes("UTF-8");
        Response good = new Response(200, Integer.toString(content.length), null, content);
        yes(Arrays.equals(PluginDownload.receive(good), content), "byte-for-byte preview");
        yes(good.opened && good.closed && good.disconnected, "stream and connection closed");
        yes(!good.getInstanceFollowRedirects() && !good.getUseCaches() && !good.getAllowUserInteraction(), "network isolation");
        yes(good.getConnectTimeout() > 0 && good.getReadTimeout() > 0, "timeouts");
        yes("identity".equals(good.getRequestProperty("Accept-Encoding")) && "GET".equals(good.getRequestMethod()), "request shape");
        yes(good.getRequestProperty("Cookie") == null && good.getRequestProperty("Referer") == null
                && good.getRequestProperty("Authorization") == null, "no app-supplied credentials");
        Response boundary = new Response(200, null, "identity", new byte[PluginDownload.MAX_BYTES]);
        yes(PluginDownload.receive(boundary).length == PluginDownload.MAX_BYTES, "exact size allowed without length");
        for (int code : new int[]{201,204,206,301,302,307,308,401,404,429}) {
            Response no = new Response(code, null, null, content);
            rejected(() -> PluginDownload.receive(no));
            yes(!no.opened && no.disconnected, "non-200 body not read: " + code);
        }
        for (String length : new String[]{"65537", "9999999999999999999", "-1", "3, 5", "x", ""}) {
            Response bad = new Response(200,length,null,content);
            rejected(() -> PluginDownload.receive(bad));
            yes(!bad.opened && bad.disconnected, "invalid declared length");
        }
        Response compressed = new Response(200,null,"gzip",content);
        rejected(() -> PluginDownload.receive(compressed));
        yes(!compressed.opened && compressed.disconnected, "no decompression");
        for (Response invalid : new Response[]{new Response(200,null,null,new byte[0]),
                new Response(200,null,null,new byte[65537]), new Response(200,"32",null,content)}) {
            rejected(() -> PluginDownload.receive(invalid));
            yes(invalid.closed && invalid.disconnected, "error cleanup");
        }
        if (args.length == 1) {
            byte[] data = PluginDownload.fetch(args[0]);
            yes(data.length > 0 && data.length <= PluginDownload.MAX_BYTES,"optional HTTPS smoke");
        }
        System.out.println("PluginDownload: " + cases + " checks passed");
    }
}
