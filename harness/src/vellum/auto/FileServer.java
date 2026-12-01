package vellum.auto;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class FileServer implements AutoCloseable {
    private final Path modsDir;
    private final Path packDir;
    private final String name;
    private HttpServer server;
    private ExecutorService pool;

    public FileServer(Path modsDir, String name) {
        this(modsDir, null, name);
    }

    public FileServer(Path modsDir, Path packDir, String name) {
        this.modsDir = modsDir;
        this.packDir = packDir;
        this.name = name;
    }

    public int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    public Manifest manifest() throws IOException {
        return Manifest.scan(modsDir, packDir, name);
    }

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 16);
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "vellum-autoinstall-http");
            t.setDaemon(true);
            t.setContextClassLoader(FileServer.class.getClassLoader());
            return t;
        });
        server.setExecutor(pool);
        server.createContext("/vellum/manifest.json", this::manifest);
        server.createContext("/vellum/files/", this::file);
        server.start();
        return server.getAddress().getPort();
    }

    void manifest(HttpExchange ex) throws IOException {
        try (ex) {
            byte[] body = manifest().json();
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }

    void file(HttpExchange ex) throws IOException {
        try (ex) {
            String path = ex.getRequestURI().getPath();
            String hash = path.substring(path.lastIndexOf('/') + 1);
            Path found = null;
            if (hash.matches("[0-9a-f]{64}")) {
                for (Manifest.Entry e : manifest().entries()) {
                    if (e.sha256().equals(hash)) {
                        found = (Manifest.isPack(e.name()) ? packDir : modsDir).resolve(e.name());
                    }
                }
            }
            if (found == null || !Files.isRegularFile(found)) {
                ex.sendResponseHeaders(404, -1);
                return;
            }
            ex.getResponseHeaders().set("Content-Type", "application/java-archive");
            ex.sendResponseHeaders(200, Files.size(found));
            try (OutputStream out = ex.getResponseBody()) {
                Files.copy(found, out);
            }
        }
    }

    @Override
    public void close() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
    }
}
