package vellum.auto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.fabricmc.loader.vellum.JSONParser;

public final class Packs {
    private Packs() {
    }

    public record Pack(String id, String name, int mods, List<String> servers, Path dir) {
    }

    static final Path ROOT = Path.of(".vellum/packs");
    static volatile String active = "";

    public static String idOf(String manifestHash) {
        return manifestHash.length() > 16 ? manifestHash.substring(0, 16) : manifestHash;
    }

    public static Path dir(String manifestHash) {
        return ROOT.resolve(idOf(manifestHash).replaceAll("[^0-9a-f]", "_"));
    }

    public static String active() {
        return active;
    }

    public static void activate(Path profile) {
        active = profile == null ? "" : profile.getFileName().toString();
    }

    public static boolean isActiveId(String id) {
        return !active.isEmpty() && active.equals(id);
    }

    public static void restore(String id) {
        active = id;
    }

    public static boolean isActive(String manifestHash) {
        return !active.isEmpty() && active.equals(dir(manifestHash).getFileName().toString());
    }

    public static Path root() {
        return ROOT;
    }

    public static synchronized void record(Path dir, String name, String server) {
        Map<String, Object> meta = new LinkedHashMap<>(meta(dir));
        TreeSet<String> servers = new TreeSet<>();
        if (meta.get("servers") instanceof List<?> l) {
            for (Object s : l) {
                servers.add(String.valueOf(s));
            }
        }
        servers.add(server);
        meta.put("name", name);
        meta.put("servers", new ArrayList<>(servers));
        write(dir, meta);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> meta(Path dir) {
        try {
            Path file = dir.resolve("pack.json");
            return Files.isRegularFile(file) ? JSONParser.parseObject(Files.readString(file, StandardCharsets.UTF_8)) : Map.of();
        } catch (IOException | RuntimeException e) {
            return Map.of();
        }
    }

    public static synchronized void write(Path dir, Map<String, Object> meta) {
        try {
            Files.createDirectories(dir);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", meta.getOrDefault("name", ""));
            out.put("servers", meta.containsKey("servers") ? meta.get("servers") : meta(dir).getOrDefault("servers", List.of()));
            for (var e : meta.entrySet()) {
                out.putIfAbsent(e.getKey(), e.getValue());
            }
            Path part = dir.resolve("pack.json.part");
            Files.writeString(part, toJson(out), StandardCharsets.UTF_8);
            Files.move(part, dir.resolve("pack.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String toJson(Object value) {
        StringBuilder sb = new StringBuilder();
        appendJson(sb, value);
        return sb.toString();
    }

    private static void appendJson(StringBuilder sb, Object value) {
        if (value instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (var e : m.entrySet()) {
                sb.append(first ? "" : ",").append(Manifest.quoted(String.valueOf(e.getKey()))).append(':');
                appendJson(sb, e.getValue());
                first = false;
            }
            sb.append('}');
        } else if (value instanceof Iterable<?> it) {
            sb.append('[');
            boolean first = true;
            for (Object o : it) {
                sb.append(first ? "" : ",");
                appendJson(sb, o);
                first = false;
            }
            sb.append(']');
        } else if (value instanceof Number || value instanceof Boolean) {
            sb.append(value);
        } else if (value == null || value == JSONParser.NULL) {
            sb.append("null");
        } else {
            sb.append(Manifest.quoted(String.valueOf(value)));
        }
    }

    @SuppressWarnings("unchecked")
    static Pack read(Path dir) {
        try {
            Path file = dir.resolve("pack.json");
            if (!Files.isRegularFile(file)) {
                return null;
            }
            Map<String, Object> o = JSONParser.parseObject(Files.readString(file, StandardCharsets.UTF_8));
            List<String> servers = new ArrayList<>();
            if (o.get("servers") instanceof List<?> l) {
                for (Object s : l) {
                    servers.add(String.valueOf(s));
                }
            }
            int mods = 0;
            Path mdir = dir.resolve("mods");
            if (Files.isDirectory(mdir)) {
                try (var s = Files.list(mdir)) {
                    mods = (int) s.filter(p -> p.toString().endsWith(".jar")).count();
                }
            }
            return new Pack(dir.getFileName().toString(), String.valueOf(o.getOrDefault("name", "")), mods, servers, dir);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static List<Pack> list() {
        List<Pack> out = new ArrayList<>();
        if (Files.isDirectory(ROOT)) {
            try (var s = Files.list(ROOT)) {
                for (Path d : s.sorted().toList()) {
                    Pack p = read(d);
                    if (p != null) {
                        out.add(p);
                    }
                }
            } catch (IOException e) {
                return out;
            }
        }
        return out;
    }
}
