package vellum.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.vellum.JSONParser;

public record Mrpack(Path zip, String name, String versionId, String summary, Map<String, String> dependencies,
        List<Entry> files, Limits limits) {
    public enum Side {
        CLIENT, SERVER
    }

    public record Limits(int maxFiles, long maxFileSize, long maxTotalSize, int maxOverrideEntries, long maxOverrideBytes,
            int maxIndexBytes) {
        public static final Limits DEFAULT = new Limits(2000, 1L << 30, 8L << 30, 20000, 1L << 30, 8 << 20);
    }

    public record Entry(String path, String sha1, String sha512, long size, List<String> downloads, String client, String server) {
        public boolean supports(Side side) {
            return !(side == Side.CLIENT ? client : server).equals("unsupported");
        }
    }

    public static final List<String> TOP_FOLDERS = List.of("mods", "resourcepacks", "shaderpacks", "config");
    static final Map<String, String> LOADERS = Map.of("fabric-loader", "fabric", "quilt-loader", "quilt", "forge", "forge",
            "neoforge", "neoforge");

    public String minecraft() {
        return dependencies.get("minecraft");
    }

    public String loader() {
        for (String key : LOADERS.keySet()) {
            if (dependencies.containsKey(key)) {
                return LOADERS.get(key);
            }
        }
        return "";
    }

    public String loaderVersion() {
        for (String key : LOADERS.keySet()) {
            if (dependencies.containsKey(key)) {
                return dependencies.get(key);
            }
        }
        return "";
    }

    public List<Entry> forSide(Side side) {
        return files.stream().filter(e -> e.supports(side)).toList();
    }

    public static Mrpack open(Path zip, HostPolicy hosts) throws IOException {
        return open(zip, hosts, Limits.DEFAULT);
    }

    public static Mrpack open(Path zip, HostPolicy hosts, Limits limits) throws IOException {
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            ZipEntry idx = zf.getEntry("modrinth.index.json");
            if (idx == null || idx.isDirectory()) {
                throw new IllegalArgumentException("not a modpack: modrinth.index.json is missing");
            }
            byte[] raw;
            try (InputStream in = zf.getInputStream(idx)) {
                raw = Http.readLimited(in, limits.maxIndexBytes(), () -> false);
            } catch (IOException e) {
                throw new IllegalArgumentException("modrinth.index.json is unreadable or too large: " + e.getMessage());
            }
            Mrpack pack = parse(zip, new String(raw, java.nio.charset.StandardCharsets.UTF_8), hosts, limits);
            checkOverrideNames(zf, limits);
            return pack;
        } catch (java.util.zip.ZipException e) {
            throw new IllegalArgumentException("not a zip file: " + e.getMessage());
        }
    }

    static Mrpack parse(Path zip, String json, HostPolicy hosts, Limits limits) {
        Map<String, Object> root;
        try {
            root = JSONParser.parseObject(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("modrinth.index.json is not valid JSON: " + e.getMessage());
        }
        String w = "index";
        if (Json.number(root, "formatVersion", -1, w) != 1) {
            throw new IllegalArgumentException("unsupported formatVersion, only 1 is understood");
        }
        if (!"minecraft".equals(Json.string(root, "game", true, w))) {
            throw new IllegalArgumentException("pack is not for minecraft");
        }
        String name = Json.string(root, "name", true, w);
        String versionId = Json.string(root, "versionId", true, w);
        if (name.length() > 256 || versionId.length() > 256 || hasControl(name) || hasControl(versionId)) {
            throw new IllegalArgumentException("pack name or versionId is malformed");
        }
        String summary = Json.string(root, "summary", false, w);
        Map<String, String> deps = new LinkedHashMap<>();
        for (var e : Json.object(root, "dependencies", true, w).entrySet()) {
            if (!(e.getValue() instanceof String v) || v.isBlank() || v.length() > 128 || hasControl(v)) {
                throw new IllegalArgumentException("dependency " + e.getKey() + " has no usable version");
            }
            if (e.getKey().equals("minecraft") || LOADERS.containsKey(e.getKey())) {
                deps.put(e.getKey(), v);
            }
        }
        if (!deps.containsKey("minecraft")) {
            throw new IllegalArgumentException("dependencies do not name a minecraft version");
        }
        if (deps.keySet().stream().filter(LOADERS::containsKey).count() > 1) {
            throw new IllegalArgumentException("dependencies name more than one mod loader");
        }
        List<Object> raw = Json.array(root, "files", true, w);
        if (raw.size() > limits.maxFiles()) {
            throw new IllegalArgumentException("pack lists " + raw.size() + " files, the limit is " + limits.maxFiles());
        }
        List<Entry> files = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        long total = 0;
        for (Object o : raw) {
            Map<String, Object> f = Json.element(o, "file entry");
            String path = checkPath(Json.string(f, "path", true, "file entry"));
            String where = "file " + path;
            if (!seen.add(path.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("duplicate path " + path);
            }
            Map<String, Object> hashes = Json.object(f, "hashes", true, where);
            String sha512 = Json.string(hashes, "sha512", true, where).toLowerCase(Locale.ROOT);
            String sha1 = Json.string(hashes, "sha1", false, where).toLowerCase(Locale.ROOT);
            if (!isHex(sha512, 128)) {
                throw new IllegalArgumentException(where + ": sha512 must be 128 hex digits");
            }
            if (!sha1.isEmpty() && !isHex(sha1, 40)) {
                throw new IllegalArgumentException(where + ": sha1 must be 40 hex digits");
            }
            long size = Json.number(f, "fileSize", -1, where);
            if (size < 0 || size > limits.maxFileSize()) {
                throw new IllegalArgumentException(where + ": file size " + size + " is out of range");
            }
            total += size;
            if (total > limits.maxTotalSize()) {
                throw new IllegalArgumentException("pack is larger than " + limits.maxTotalSize() + " bytes");
            }
            List<Object> dl = Json.array(f, "downloads", true, where);
            if (dl.isEmpty() || dl.size() > 8) {
                throw new IllegalArgumentException(where + ": needs between 1 and 8 download urls");
            }
            List<String> urls = new ArrayList<>();
            for (Object u : dl) {
                if (!(u instanceof String s)) {
                    throw new IllegalArgumentException(where + ": download url is not a string");
                }
                try {
                    hosts.check(s);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(where + ": " + e.getMessage());
                }
                urls.add(s);
            }
            Map<String, Object> env = Json.object(f, "env", false, where);
            files.add(new Entry(path, sha1, sha512, size, List.copyOf(urls), envValue(env, "client", where),
                    envValue(env, "server", where)));
        }
        return new Mrpack(zip, name, versionId, summary, Collections.unmodifiableMap(deps), List.copyOf(files), limits);
    }

    private static String envValue(Map<String, Object> env, String side, String where) {
        String v = Json.string(env, side, false, where + " env");
        if (v.isEmpty()) {
            return "required";
        }
        if (!v.equals("required") && !v.equals("optional") && !v.equals("unsupported")) {
            throw new IllegalArgumentException(where + ": env." + side + " is not required, optional or unsupported");
        }
        return v;
    }

    private static boolean hasControl(String s) {
        return s.chars().anyMatch(c -> c < 0x20 || c == 0x7f);
    }

    private static boolean isHex(String s, int len) {
        if (s.length() != len) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            if (Character.digit(s.charAt(i), 16) < 0 || s.charAt(i) > 'f') {
                return false;
            }
        }
        return true;
    }

    public static String checkPath(String p) {
        if (p.isEmpty() || p.length() > 260) {
            throw new IllegalArgumentException("path is empty or too long");
        }
        if (p.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("path uses a backslash: " + p);
        }
        if (p.startsWith("/") || p.indexOf(':') >= 0) {
            throw new IllegalArgumentException("path is absolute: " + p);
        }
        if (hasControl(p)) {
            throw new IllegalArgumentException("path has control characters");
        }
        String[] parts = p.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("path escapes or is not clean: " + p);
            }
        }
        if (parts.length < 2 || !TOP_FOLDERS.contains(parts[0])) {
            throw new IllegalArgumentException("path outside the allowed folders " + TOP_FOLDERS + ": " + p);
        }
        return p;
    }

    private static String overrideRelative(String entryName, String prefix) {
        return entryName.startsWith(prefix) ? entryName.substring(prefix.length()) : null;
    }

    private static void checkOverrideNames(ZipFile zf, Limits limits) {
        int count = 0;
        Enumeration<? extends ZipEntry> en = zf.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            String rel = relativeOverride(e.getName());
            if (rel == null) {
                continue;
            }
            if (++count > limits.maxOverrideEntries()) {
                throw new IllegalArgumentException("too many override entries");
            }
            if (!e.isDirectory() && !rel.isEmpty()) {
                String first = rel.indexOf('/') < 0 ? rel : rel.substring(0, rel.indexOf('/'));
                boolean extracted = TOP_FOLDERS.contains(first);
                if (rel.indexOf('\\') >= 0 || rel.startsWith("/") || first.indexOf(':') >= 0 || (extracted && rel.indexOf(':') >= 0)) {
                    throw new IllegalArgumentException("unsafe override path: " + e.getName());
                }
                for (String part : rel.split("/", -1)) {
                    if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                        throw new IllegalArgumentException("unsafe override path: " + e.getName());
                    }
                }
            }
        }
    }

    private static String relativeOverride(String name) {
        for (String prefix : new String[]{"overrides/", "client-overrides/", "server-overrides/"}) {
            String rel = overrideRelative(name, prefix);
            if (rel != null) {
                return rel;
            }
        }
        return null;
    }

    public List<String> extractOverrides(Side side, Path dest) throws IOException {
        String sidePrefix = side == Side.CLIENT ? "client-overrides/" : "server-overrides/";
        Map<String, ZipEntry> chosen = new LinkedHashMap<>();
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            checkOverrideNames(zf, limits);
            for (String prefix : new String[]{"overrides/", sidePrefix}) {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    String rel = overrideRelative(e.getName(), prefix);
                    if (rel == null || e.isDirectory() || rel.isEmpty()) {
                        continue;
                    }
                    String first = rel.indexOf('/') < 0 ? "" : rel.substring(0, rel.indexOf('/'));
                    if (!TOP_FOLDERS.contains(first)) {
                        continue;
                    }
                    checkPath(rel);
                    chosen.put(rel, e);
                }
            }
            Path base = dest.toAbsolutePath().normalize();
            long written = 0;
            for (var c : chosen.entrySet()) {
                Path target = base.resolve(c.getKey()).normalize();
                if (!target.startsWith(base)) {
                    throw new IllegalArgumentException("unsafe override path: " + c.getKey());
                }
                Files.createDirectories(target.getParent());
                Path part = target.resolveSibling(target.getFileName() + ".part");
                try (InputStream in = zf.getInputStream(c.getValue()); OutputStream out = Files.newOutputStream(part)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        written += n;
                        if (written > limits.maxOverrideBytes()) {
                            throw new IllegalArgumentException("overrides are larger than " + limits.maxOverrideBytes() + " bytes");
                        }
                        out.write(buf, 0, n);
                    }
                } catch (IOException | RuntimeException e) {
                    Files.deleteIfExists(part);
                    throw e;
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return new ArrayList<>(chosen.keySet());
    }
}
