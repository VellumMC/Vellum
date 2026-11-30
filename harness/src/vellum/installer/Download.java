package vellum.installer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

final class Download {
    static final int CONNECT_MILLIS = 8000;
    static final int READ_MILLIS = 30000;
    static final int MAX_REDIRECTS = 4;

    private Download() {
    }

    static InputStream open(Hosts hosts, Hosts.Kind kind, String url, String userAgent) throws IOException {
        URI cur;
        try {
            cur = hosts.check(kind, url);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        if (hosts.isFile(url)) {
            return cur.toURL().openStream();
        }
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
                if (loc == null || hop >= MAX_REDIRECTS) {
                    throw new IOException("unexpected redirect (" + code + ") from " + cur.getHost());
                }
                try {
                    cur = hosts.checkRedirect(kind, cur.resolve(loc).toString());
                } catch (IllegalArgumentException e) {
                    throw new IOException("redirect refused: " + e.getMessage(), e);
                }
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("server answered " + code + " for " + cur.getHost() + cur.getPath());
            }
            return c.getInputStream();
        }
    }

    static byte[] bytes(Hosts hosts, Hosts.Kind kind, String url, long limit, String userAgent) throws IOException {
        try (InputStream in = open(hosts, kind, url, userAgent)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) {
                    throw new IOException("response larger than " + limit + " bytes");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    record Expect(String sha1, String sha256, long size) {
        static Expect of(Artifact a) {
            return new Expect(a.sha1(), a.sha256(), a.size());
        }
    }

    static void file(Hosts hosts, Hosts.Kind kind, String url, Path dest, Expect expect, String label, String userAgent,
            Progress progress) throws IOException {
        try (InputStream in = open(hosts, kind, url, userAgent)) {
            stream(in, dest, expect, label, progress);
        }
    }

    static void stream(InputStream in, Path dest, Expect expect, String label, Progress progress) throws IOException {
        long cap = expect.size() > 0 ? expect.size() : Artifact.MAX_SIZE;
        MessageDigest s1 = Fs.digest("SHA-1");
        MessageDigest s256 = Fs.digest("SHA-256");
        Path tmp = Fs.temp(dest);
        try {
            long total = 0;
            try (OutputStream out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > cap) {
                        throw new IOException(label + " is larger than expected (" + cap + " bytes)");
                    }
                    s1.update(buf, 0, n);
                    s256.update(buf, 0, n);
                    out.write(buf, 0, n);
                    progress.update("Downloading " + label, cap > 0 ? Math.min(1.0, (double) total / cap) : 0);
                }
            }
            if (expect.size() > 0 && total != expect.size()) {
                throw new IOException(label + " has the wrong size (" + total + " instead of " + expect.size() + ")");
            }
            if (total == 0) {
                throw new IOException(label + " is empty");
            }
            if (expect.sha256() != null && !HexFormat.of().formatHex(s256.digest()).equalsIgnoreCase(expect.sha256())) {
                throw new IOException("SHA-256 mismatch for " + label + ", nothing was written");
            }
            if (expect.sha1() != null && !HexFormat.of().formatHex(s1.digest()).equalsIgnoreCase(expect.sha1())) {
                throw new IOException("SHA-1 mismatch for " + label + ", nothing was written");
            }
            Fs.move(tmp, dest);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
