package vellum.pack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.function.BooleanSupplier;

final class Http {
    static final int CONNECT_MILLIS = 8000;
    static final int READ_MILLIS = 30000;
    static final int MAX_REDIRECTS = 4;

    private Http() {
    }

    static HttpURLConnection connect(URI uri, HostPolicy redirects, String userAgent) throws IOException {
        URI cur = uri;
        for (int hop = 0; ; hop++) {
            HttpURLConnection c = (HttpURLConnection) cur.toURL().openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(CONNECT_MILLIS);
            c.setReadTimeout(READ_MILLIS);
            c.setRequestProperty("User-Agent", userAgent);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (redirects == null || loc == null || hop >= MAX_REDIRECTS) {
                    throw new IOException("unexpected redirect (" + code + ") from " + cur.getHost());
                }
                try {
                    cur = redirects.checkRedirect(cur.resolve(loc).toString());
                } catch (IllegalArgumentException e) {
                    throw new IOException("redirect refused: " + e.getMessage(), e);
                }
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("server answered " + code + " for " + cur.getHost() + cur.getPath());
            }
            return c;
        }
    }

    static byte[] readLimited(InputStream in, long limit, BooleanSupplier cancelled) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            if (cancelled.getAsBoolean()) {
                throw new PackInstaller.Cancelled();
            }
            total += n;
            if (total > limit) {
                throw new IOException("response larger than " + limit + " bytes");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
