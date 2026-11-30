package vellum.launch;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class ServerLayout {
    public record Layout(Path gameJar, List<Path> libraries) {
    }

    public record Entry(String hash, String id, String path) {
    }

    static final String VERSIONS_LIST = "META-INF/versions.list";

    private ServerLayout() {
    }

    public static boolean isBundler(Path jar) {
        return GameClasspath.contains(jar, List.of(VERSIONS_LIST));
    }

    public static List<Entry> parseList(String text) {
        List<Entry> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String[] f = line.split("\t");
            if (f.length >= 3) {
                out.add(new Entry(f[0].strip(), f[1].strip(), f[2].strip()));
            }
        }
        return out;
    }

    public static Layout fromExtracted(Path dir) throws IOException {
        Path game = null;
        Path list = dir.resolve(VERSIONS_LIST);
        if (Files.isRegularFile(list)) {
            List<Entry> e = parseList(Files.readString(list, StandardCharsets.UTF_8));
            if (!e.isEmpty()) {
                game = dir.resolve("META-INF/versions").resolve(e.get(0).path());
            }
        }
        if (game == null) {
            try (Stream<Path> s = Files.walk(dir.resolve("META-INF/versions"))) {
                game = s.filter(p -> p.toString().endsWith(".jar")).sorted().findFirst().orElse(null);
            }
        }
        if (game == null || !Files.isRegularFile(game)) {
            throw new IOException("no game jar under " + dir.resolve("META-INF/versions"));
        }
        List<Path> libs = new ArrayList<>();
        try (Stream<Path> s = Files.walk(dir.resolve("META-INF/libraries"))) {
            libs.addAll(s.filter(p -> p.toString().endsWith(".jar")).sorted().toList());
        }
        return new Layout(game, libs);
    }

    public static String cacheKey(Path serverJar) throws IOException {
        try (ZipFile z = new ZipFile(serverJar.toFile())) {
            ZipEntry e = z.getEntry(VERSIONS_LIST);
            if (e != null) {
                try (InputStream in = z.getInputStream(e)) {
                    List<Entry> l = parseList(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    if (!l.isEmpty() && l.get(0).hash().matches("[0-9a-fA-F]{8,64}")) {
                        return l.get(0).hash().toLowerCase();
                    }
                }
            }
        }
        return Long.toHexString(Files.size(serverJar)) + "-" + Long.toHexString(Files.getLastModifiedTime(serverJar).toMillis());
    }

    public static Layout extract(Path serverJar, Path cacheRoot) throws IOException {
        Path dir = cacheRoot.resolve(cacheKey(serverJar)).toAbsolutePath().normalize();
        Path done = dir.resolve(".complete");
        if (!Files.exists(done)) {
            Files.createDirectories(dir);
            try (ZipFile z = new ZipFile(serverJar.toFile())) {
                Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String n = e.getName();
                    boolean want = n.equals(VERSIONS_LIST) || n.startsWith("META-INF/versions/") || n.startsWith("META-INF/libraries/");
                    if (!want || e.isDirectory()) {
                        continue;
                    }
                    Path t = dir.resolve(n).normalize();
                    if (!t.startsWith(dir)) {
                        throw new IOException("unsafe entry " + n);
                    }
                    Files.createDirectories(t.getParent());
                    try (InputStream in = z.getInputStream(e)) {
                        Files.copy(in, t, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            Files.writeString(done, "ok\n");
        }
        return fromExtracted(dir);
    }
}
