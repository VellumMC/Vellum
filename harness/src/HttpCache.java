import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

public final class HttpCache {
    private HttpCache() {
    }

    record Outcome(int generation, long time, int status, String message, byte[] body, List<String[]> headers,
                   String exceptionClass, String exceptionMessage) {
    }

    static final Map<String, Outcome> ENTRIES = new ConcurrentHashMap<>();
    static final long TTL_MS = 30 * 60 * 1000L;
    static final int MAX_BODY = 4 << 20;

    public static volatile int generation;

    public static URLConnection openConnection(URL u) throws IOException {
        URLConnection real = u.openConnection();
        String p = u.getProtocol();
        if (!(real instanceof HttpURLConnection h) || !(p.equals("http") || p.equals("https"))) {
            return real;
        }
        return new Conn(u, h);
    }

    public static InputStream openStream(URL u) throws IOException {
        return openConnection(u).getInputStream();
    }

    static final class Conn extends HttpURLConnection {
        final HttpURLConnection real;
        final String origin;
        final TreeMap<String, String> props = new TreeMap<>();
        Outcome outcome;
        InputStream passthrough;
        boolean noCache;
        boolean replayed;

        Conn(URL u, HttpURLConnection real) {
            super(u);
            this.real = real;
            this.origin = u.toString();
        }

        String key() {
            return origin + "|" + props;
        }

        boolean cacheable() {
            return !noCache && !real.getDoOutput() && real.getRequestMethod().equals("GET");
        }

        Outcome resolve() {
            if (outcome != null || passthrough != null) {
                return outcome;
            }
            if (!cacheable()) {
                return null;
            }
            Outcome old = ENTRIES.get(key());
            if (old != null && old.generation < generation && System.currentTimeMillis() - old.time < TTL_MS) {
                BootLoop.ERR.println("  http cache hit " + real.getURL());
                replayed = true;
                return outcome = old;
            }
            long t0 = System.nanoTime();
            outcome = record();
            BootLoop.ERR.println("  http fetch " + origin + " " + (System.nanoTime() - t0) / 1_000_000 + " ms "
                    + (outcome == null ? "passthrough" : outcome.exceptionClass != null ? outcome.exceptionClass
                    : String.valueOf(outcome.status)));
            return outcome;
        }

        Outcome record() {
            int status = 0;
            String message = null;
            byte[] body = new byte[0];
            List<String[]> headers = new ArrayList<>();
            String exClass = null;
            String exMessage = null;
            try {
                status = real.getResponseCode();
                message = real.getResponseMessage();
                for (int i = 0; ; i++) {
                    String v = real.getHeaderField(i);
                    if (v == null && real.getHeaderFieldKey(i) == null) {
                        break;
                    }
                    headers.add(new String[]{real.getHeaderFieldKey(i), v});
                }
                long length = real.getContentLengthLong();
                InputStream in = status < 400 ? real.getInputStream() : real.getErrorStream();
                if (in != null) {
                    if (length < 0 || length > MAX_BODY) {
                        passthrough = in;
                        return null;
                    }
                    body = in.readAllBytes();
                    in.close();
                }
            } catch (IOException e) {
                exClass = e.getClass().getName();
                exMessage = e.getMessage();
            }
            Outcome o = new Outcome(generation, System.currentTimeMillis(), status, message, body, headers, exClass, exMessage);
            ENTRIES.put(key(), o);
            return o;
        }

        @Override
        public void connect() throws IOException {
            if (!cacheable() || ENTRIES.get(key()) == null) {
                real.connect();
            }
            connected = true;
        }

        @Override
        public void disconnect() {
            real.disconnect();
        }

        @Override
        public boolean usingProxy() {
            return real.usingProxy();
        }

        @Override
        public void setRequestMethod(String m) throws ProtocolException {
            real.setRequestMethod(m);
            method = m;
        }

        @Override
        public String getRequestMethod() {
            return real.getRequestMethod();
        }

        @Override
        public void setRequestProperty(String k, String v) {
            real.setRequestProperty(k, v);
            if (k != null) {
                props.put(k, v);
            }
        }

        @Override
        public void addRequestProperty(String k, String v) {
            real.addRequestProperty(k, v);
            if (k != null) {
                props.merge(k, v, (a, b) -> a + "," + b);
            }
        }

        @Override
        public String getRequestProperty(String k) {
            return real.getRequestProperty(k);
        }

        @Override
        public Map<String, List<String>> getRequestProperties() {
            return real.getRequestProperties();
        }

        @Override
        public void setDoOutput(boolean b) {
            super.setDoOutput(b);
            real.setDoOutput(b);
        }

        @Override
        public void setDoInput(boolean b) {
            super.setDoInput(b);
            real.setDoInput(b);
        }

        @Override
        public void setUseCaches(boolean b) {
            super.setUseCaches(b);
            real.setUseCaches(b);
        }

        @Override
        public void setConnectTimeout(int t) {
            super.setConnectTimeout(t);
            real.setConnectTimeout(t);
        }

        @Override
        public void setReadTimeout(int t) {
            super.setReadTimeout(t);
            real.setReadTimeout(t);
        }

        @Override
        public void setInstanceFollowRedirects(boolean b) {
            super.setInstanceFollowRedirects(b);
            real.setInstanceFollowRedirects(b);
        }

        @Override
        public void setIfModifiedSince(long t) {
            super.setIfModifiedSince(t);
            real.setIfModifiedSince(t);
            noCache = true;
        }

        @Override
        public void setAllowUserInteraction(boolean b) {
            super.setAllowUserInteraction(b);
            real.setAllowUserInteraction(b);
        }

        @Override
        public void setChunkedStreamingMode(int n) {
            real.setChunkedStreamingMode(n);
            noCache = true;
        }

        @Override
        public void setFixedLengthStreamingMode(int n) {
            real.setFixedLengthStreamingMode(n);
            noCache = true;
        }

        @Override
        public void setFixedLengthStreamingMode(long n) {
            real.setFixedLengthStreamingMode(n);
            noCache = true;
        }

        @Override
        public java.io.OutputStream getOutputStream() throws IOException {
            noCache = true;
            return real.getOutputStream();
        }

        @Override
        public InputStream getInputStream() throws IOException {
            Outcome o = resolve();
            if (o == null) {
                return passthrough != null ? passthrough : real.getInputStream();
            }
            if (o.exceptionClass != null) {
                throw rebuild(o);
            }
            if (o.status >= 400) {
                throw new IOException("Server returned HTTP response code: " + o.status + " for URL: " + real.getURL());
            }
            return new ByteArrayInputStream(o.body);
        }

        static IOException rebuild(Outcome o) {
            try {
                Object ex = Class.forName(o.exceptionClass).getConstructor(String.class).newInstance(o.exceptionMessage);
                if (ex instanceof IOException io) {
                    return io;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
            return new IOException(o.exceptionClass + ": " + o.exceptionMessage);
        }

        @Override
        public InputStream getErrorStream() {
            Outcome o = resolve();
            if (o == null) {
                return real.getErrorStream();
            }
            return o.status >= 400 && o.exceptionClass == null ? new ByteArrayInputStream(o.body) : null;
        }

        @Override
        public int getResponseCode() throws IOException {
            Outcome o = resolve();
            if (o == null) {
                return real.getResponseCode();
            }
            if (o.exceptionClass != null) {
                throw rebuild(o);
            }
            return o.status;
        }

        @Override
        public String getResponseMessage() throws IOException {
            Outcome o = resolve();
            return o == null ? real.getResponseMessage() : o.message;
        }

        @Override
        public String getHeaderField(String name) {
            Outcome o = resolve();
            if (o == null) {
                return real.getHeaderField(name);
            }
            for (String[] h : o.headers) {
                if (h[0] != null && h[0].equalsIgnoreCase(name)) {
                    return h[1];
                }
            }
            return null;
        }

        @Override
        public String getHeaderField(int n) {
            Outcome o = resolve();
            if (o == null) {
                return real.getHeaderField(n);
            }
            return n >= 0 && n < o.headers.size() ? o.headers.get(n)[1] : null;
        }

        @Override
        public String getHeaderFieldKey(int n) {
            Outcome o = resolve();
            if (o == null) {
                return real.getHeaderFieldKey(n);
            }
            return n >= 0 && n < o.headers.size() ? o.headers.get(n)[0] : null;
        }

        @Override
        public Map<String, List<String>> getHeaderFields() {
            Outcome o = resolve();
            if (o == null) {
                return real.getHeaderFields();
            }
            Map<String, List<String>> m = new LinkedHashMap<>();
            for (String[] h : o.headers) {
                m.computeIfAbsent(h[0], k -> new ArrayList<>()).add(h[1]);
            }
            return m;
        }
    }
}
