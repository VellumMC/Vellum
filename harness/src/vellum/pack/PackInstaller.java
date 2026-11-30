package vellum.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import vellum.auto.Packs;

public final class PackInstaller {
    public static final int THREADS = 4;
    public static final int RETRIES = 2;

    public interface Progress {
        void update(String message, double fraction);
    }

    public static final class Cancelled extends IOException {
        public Cancelled() {
            super("install cancelled");
        }
    }

    public record Source(String projectId, String versionId) {
        public static final Source NONE = new Source("", "");
    }

    public record Result(String id, Path dir, int downloaded, int overrides, int removed, long bytes) {
    }

    private final Path root;
    private final HostPolicy hosts;
    private final String userAgent;

    public PackInstaller(Path root, HostPolicy hosts, String userAgent) {
        this.root = root;
        this.hosts = hosts;
        this.userAgent = userAgent;
    }

    public static String idFor(String name, String versionId) {
        return Packs.idOf(sha256Hex((name + "\n" + versionId).getBytes(StandardCharsets.UTF_8)));
    }

    private static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Result install(Mrpack pack, Mrpack.Side side, Source source, Progress progress, AtomicBoolean cancel)
            throws IOException {
        return install(pack, side, source, idFor(pack.name(), pack.versionId()), progress, cancel);
    }

    public Result install(Mrpack pack, Mrpack.Side side, Source source, String id, Progress progress, AtomicBoolean cancel)
            throws IOException {
        if (!id.matches("[0-9a-f]{1,16}")) {
            throw new IllegalArgumentException("bad pack id " + id);
        }
        Files.createDirectories(root);
        Path dir = root.resolve(id);
        Path staging = Files.createTempDirectory(root, ".staging-");
        boolean existed = Files.isDirectory(dir);
        try {
            progress.update("Preparing " + pack.name(), 0);
            List<Mrpack.Entry> wanted = pack.forSide(side);
            long bytes = download(wanted, staging, progress, cancel);
            checkCancel(cancel);
            progress.update("Extracting overrides", 0.92);
            List<String> overrides = pack.extractOverrides(side, staging);
            checkCancel(cancel);
            Set<String> files = new LinkedHashSet<>();
            for (Mrpack.Entry e : wanted) {
                files.add(e.path());
            }
            files.addAll(overrides);
            progress.update("Installing files", 0.95);
            int removed = commit(dir, staging, files, pack, side, source);
            progress.update("Done", 1);
            return new Result(id, dir, wanted.size(), overrides.size(), removed, bytes);
        } catch (IOException | RuntimeException e) {
            if (!existed) {
                deleteTree(dir);
            }
            throw e;
        } finally {
            deleteTree(staging);
        }
    }

    private static void checkCancel(AtomicBoolean cancel) throws Cancelled {
        if (cancel.get()) {
            throw new Cancelled();
        }
    }

    private long download(List<Mrpack.Entry> wanted, Path staging, Progress progress, AtomicBoolean cancel)
            throws IOException {
        long totalBytes = 0;
        for (Mrpack.Entry e : wanted) {
            totalBytes += e.size();
        }
        AtomicBoolean abort = new AtomicBoolean();
        AtomicLong done = new AtomicLong();
        AtomicInteger finished = new AtomicInteger();
        Object lock = new Object();
        long total = Math.max(1, totalBytes);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(THREADS, Math.max(1, wanted.size())), r -> {
            Thread t = new Thread(r, "vellum-pack-download");
            t.setDaemon(true);
            return t;
        });
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Mrpack.Entry e : wanted) {
                futures.add(pool.submit(() -> {
                    Path target = staging.resolve(e.path());
                    Files.createDirectories(target.getParent());
                    fetch(e, target, () -> cancel.get() || abort.get(), n -> {
                        synchronized (lock) {
                            progress.update("Downloading " + e.path() + " (" + finished.get() + "/" + wanted.size() + ")",
                                    0.9 * Math.min(1.0, (double) done.addAndGet(n) / total));
                        }
                    });
                    synchronized (lock) {
                        progress.update("Downloaded " + e.path() + " (" + finished.incrementAndGet() + "/" + wanted.size() + ")",
                                0.9 * Math.min(1.0, (double) done.get() / total));
                    }
                    return null;
                }));
            }
            IOException failure = null;
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (ExecutionException ex) {
                    abort.set(true);
                    Throwable c = ex.getCause();
                    if (failure == null || (failure instanceof Cancelled && !(c instanceof Cancelled))) {
                        failure = c instanceof IOException io ? io : new IOException(String.valueOf(c), c);
                    }
                } catch (InterruptedException ex) {
                    abort.set(true);
                    Thread.currentThread().interrupt();
                    failure = new Cancelled();
                }
            }
            if (failure != null) {
                throw failure;
            }
        } finally {
            abort.set(true);
            pool.shutdownNow();
        }
        return done.get();
    }

    private interface Counter {
        void add(long n);
    }

    private void fetch(Mrpack.Entry e, Path target, java.util.function.BooleanSupplier stop, Counter counter) throws IOException {
        IOException last = null;
        Path part = target.resolveSibling(target.getFileName() + ".part");
        for (int attempt = 0; attempt <= RETRIES; attempt++) {
            if (stop.getAsBoolean()) {
                throw new Cancelled();
            }
            long counted = 0;
            try {
                URI uri = hosts.check(e.downloads().get(attempt % e.downloads().size()));
                HttpURLConnection c = Http.connect(uri, hosts, userAgent);
                MessageDigest d512 = MessageDigest.getInstance("SHA-512");
                MessageDigest d1 = MessageDigest.getInstance("SHA-1");
                long size = 0;
                try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (stop.getAsBoolean()) {
                            throw new Cancelled();
                        }
                        size += n;
                        if (size > e.size()) {
                            throw new IOException(e.path() + " is larger than the " + e.size() + " bytes the pack declares");
                        }
                        d512.update(buf, 0, n);
                        d1.update(buf, 0, n);
                        out.write(buf, 0, n);
                        counter.add(n);
                        counted += n;
                    }
                } finally {
                    c.disconnect();
                }
                if (size != e.size()) {
                    throw new IOException(e.path() + " is " + size + " bytes, the pack declares " + e.size());
                }
                if (!HexFormat.of().formatHex(d512.digest()).equals(e.sha512())) {
                    throw new IOException(e.path() + " does not match its sha512");
                }
                if (!e.sha1().isEmpty() && !HexFormat.of().formatHex(d1.digest()).equals(e.sha1())) {
                    throw new IOException(e.path() + " does not match its sha1");
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (Cancelled c) {
                Files.deleteIfExists(part);
                throw c;
            } catch (IOException | IllegalArgumentException | NoSuchAlgorithmException ex) {
                Files.deleteIfExists(part);
                counter.add(-counted);
                last = ex instanceof IOException io ? io : new IOException(ex.getMessage(), ex);
            }
        }
        throw new IOException("download of " + e.path() + " failed after " + (RETRIES + 1) + " attempts: " + last.getMessage(),
                last);
    }

    private int commit(Path dir, Path staging, Set<String> files, Mrpack pack, Mrpack.Side side, Source source)
            throws IOException {
        Files.createDirectories(dir);
        for (String rel : files) {
            Path from = staging.resolve(rel);
            Path to = dir.resolve(rel);
            Files.createDirectories(to.getParent());
            try {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        int removed = 0;
        if (Packs.meta(dir).get("files") instanceof List<?> old) {
            for (Object o : old) {
                if (!(o instanceof String rel) || files.contains(rel)) {
                    continue;
                }
                try {
                    Mrpack.checkPath(rel);
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                Path p = dir.resolve(rel).normalize();
                if (p.startsWith(dir) && Files.deleteIfExists(p)) {
                    removed++;
                    pruneEmpty(p.getParent(), dir);
                }
            }
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", pack.name());
        meta.put("source", "modrinth");
        meta.put("project", source.projectId());
        meta.put("version", source.versionId());
        meta.put("versionNumber", pack.versionId());
        meta.put("summary", pack.summary());
        meta.put("loader", pack.loader());
        meta.put("loaderVersion", pack.loaderVersion());
        meta.put("minecraft", pack.minecraft());
        meta.put("side", side.name().toLowerCase());
        meta.put("files", new ArrayList<>(files));
        Packs.write(dir, meta);
        return removed;
    }

    private static void pruneEmpty(Path from, Path stop) {
        Path p = from;
        while (p != null && !p.equals(stop) && p.startsWith(stop)) {
            try (var s = Files.list(p)) {
                if (s.findAny().isPresent()) {
                    return;
                }
            } catch (IOException e) {
                return;
            }
            try {
                Files.delete(p);
            } catch (IOException e) {
                return;
            }
            p = p.getParent();
        }
    }

    static void deleteTree(Path p) {
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var walk = Files.walk(p)) {
            for (Path x : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(x);
            }
        } catch (IOException ignored) {
        }
    }
}
