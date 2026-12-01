package vellum.auto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.fabricmc.loader.vellum.JSONParser;

public record Manifest(String name, List<Entry> entries) {
    public record Entry(String name, String sha256, long size) {
    }

    static final Pattern NAME = Pattern.compile("[A-Za-z0-9._+-]{1,120}\\.(jar|mrpack|zip)");
    static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    /** A modpack file a server sends instead of single mods. */
    public static boolean isPack(String name) {
        return name.endsWith(".mrpack") || name.endsWith(".zip");
    }

    public static boolean validName(String n) {
        return n != null && NAME.matcher(n).matches() && !n.contains("..");
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(Path file) throws IOException {
        try (var in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Manifest scan(Path modsDir, String name) throws IOException {
        return scan(modsDir, null, name);
    }

    /** Jars from modsDir, and modpack files from packDir when there is one. */
    public static Manifest scan(Path modsDir, Path packDir, String name) throws IOException {
        List<Entry> entries = new ArrayList<>();
        for (Path dir : packDir == null ? List.of(modsDir) : List.of(modsDir, packDir)) {
            if (Files.isDirectory(dir)) {
                try (var s = Files.list(dir)) {
                    for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                        String n = p.getFileName().toString();
                        if (validName(n) && isPack(n) == (dir == packDir)) {
                            entries.add(new Entry(n, sha256(p), Files.size(p)));
                        }
                    }
                }
            }
        }
        entries.sort(Comparator.comparing(Entry::name));
        return new Manifest(name == null ? "" : name, entries);
    }

    public byte[] json() {
        StringBuilder sb = new StringBuilder("{\"name\":").append(quote(name)).append(",\"entries\":[");
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"name\":").append(quote(e.name())).append(",\"sha256\":\"").append(e.sha256()).append("\",\"size\":").append(e.size()).append('}');
        }
        return sb.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    public String hash() {
        return sha256(json());
    }

    public long totalSize() {
        long t = 0;
        for (Entry e : entries) {
            t += e.size();
        }
        return t;
    }

    public static String quoted(String s) {
        return quote(s);
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    @SuppressWarnings("unchecked")
    public static Manifest parse(byte[] json, AutoConfig limits) {
        Map<String, Object> root = JSONParser.parseObject(new String(json, StandardCharsets.UTF_8));
        if (!(root.get("entries") instanceof List<?> list) || !(root.get("name") instanceof String name)) {
            throw new IllegalArgumentException("malformed manifest");
        }
        if (list.size() > limits.maxFiles()) {
            throw new IllegalArgumentException("too many files: " + list.size());
        }
        List<Entry> entries = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        long total = 0;
        for (Object o : list) {
            Map<String, Object> m = (Map<String, Object>) o;
            String n = (String) m.get("name");
            String h = (String) m.get("sha256");
            Object sz = m.get("size");
            if (!validName(n) || !seen.add(n) || h == null || !HASH.matcher(h).matches() || !(sz instanceof Number num) || num.longValue() < 0) {
                throw new IllegalArgumentException("invalid entry: " + n);
            }
            total += num.longValue();
            if (total > limits.maxTotalBytes()) {
                throw new IllegalArgumentException("modpack too large");
            }
            entries.add(new Entry(n, h, num.longValue()));
        }
        return new Manifest(name, entries);
    }
}
