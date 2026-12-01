package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class PrismMeta {
    public static final String UID = PrismPatchSet.SITE_UID;
    public static final String NAME = "Vellum";
    public static final String MAIN_CLASS = "vellum.launch.ClientMain";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'+00:00'");

    private PrismMeta() {
    }

    public static String entryId(String version, String mc, boolean multi) {
        return multi ? version + "+" + mc : version;
    }

    public static String now() {
        return TIME.format(OffsetDateTime.now(ZoneOffset.UTC));
    }

    public static String libraryPath(String version) {
        return "net/vellum/vellum-client/" + version + "/vellum-client-" + version + ".jar";
    }

    static Map<String, Object> component(String version, String mc, Artifact a, String releaseTime, String ident) {
        Map<String, Object> art = new LinkedHashMap<>();
        art.put("path", libraryPath(version));
        art.put("url", a.url());
        art.put("sha1", a.sha1());
        art.put("size", a.size());
        Map<String, Object> dl = new LinkedHashMap<>();
        dl.put("artifact", art);
        Map<String, Object> lib = new LinkedHashMap<>();
        lib.put("name", "net.vellum:vellum-client:" + version);
        lib.put("downloads", dl);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("uid", "net.minecraft");
        req.put("equals", mc);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("formatVersion", 1L);
        c.put("uid", UID);
        c.put("name", NAME);
        c.put("version", ident);
        c.put("type", isRelease(version) ? "release" : "snapshot");
        c.put("releaseTime", releaseTime);
        c.put("order", 10L);
        c.put("mcVersion", mc);
        c.put("requires", List.of(req));
        c.put("mainClass", MAIN_CLASS);
        c.put("+jvmArgs", OfficialInstall.JVM_ARGS);
        c.put("libraries", List.of(lib));
        return c;
    }

    static boolean isRelease(String version) {
        return !version.contains("-");
    }

    private static final Pattern SPLIT = Pattern.compile("[.+-]");

    static int compareVersions(String a, String b) {
        String[] x = SPLIT.split(a);
        String[] y = SPLIT.split(b);
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            boolean nx = x[i].matches("\\d+");
            boolean ny = y[i].matches("\\d+");
            int c;
            if (nx && ny) {
                c = new java.math.BigInteger(x[i]).compareTo(new java.math.BigInteger(y[i]));
            } else if (nx != ny) {
                c = nx ? -1 : 1;
            } else {
                c = x[i].compareTo(y[i]);
            }
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(x.length, y.length);
    }

    @SuppressWarnings("unchecked")
    static String mcOf(Map<String, Object> entry) {
        Object r = entry.get("requires");
        if (r instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> m && m.get("equals") instanceof String s) {
            return s;
        }
        return "";
    }

    public static Report seedClient(Path data, Pick pick, Hosts hosts, String agent, Progress progress) throws IOException {
        if (!Files.isDirectory(data)) {
            throw new IOException("Prism has no data folder at " + data + " yet. Start Prism once, then try again.");
        }
        Report report = new Report();
        Artifact a = pick.client().artifact();
        Path jar = data.resolve("libraries").resolve(libraryPath(pick.version()));
        if (Fs.sameContent(jar, a.sha256())) {
            report.skipped("client jar already present: " + jar);
        } else {
            pick.client().writeTo(jar, hosts, agent, (m, f) -> progress.update(m, 0.1 + 0.7 * f));
            report.wrote(jar, "client jar for Prism's library folder");
        }
        registerLibrary(report, data, jar, libraryPath(pick.version()));
        progress.update("Done", 1.0);
        return report;
    }

    @SuppressWarnings("unchecked")
    public static Report siteMetadata(Path out, String version, List<String> mcs, Artifact a, String releaseTime) throws IOException {
        if (!Meta.SAFE_ID.matcher(version).matches()) {
            throw new IllegalArgumentException("bad version " + version);
        }
        if (mcs.isEmpty()) {
            throw new IllegalArgumentException("at least one Minecraft version is required");
        }
        for (String mc : mcs) {
            if (!Meta.SAFE_ID.matcher(mc).matches()) {
                throw new IllegalArgumentException("bad Minecraft version " + mc);
            }
        }
        if (!releaseTime.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+00:00")) {
            throw new IllegalArgumentException("release time must look like 2026-03-01T12:00:00+00:00");
        }
        if (!a.url().startsWith("https://")) {
            throw new IllegalArgumentException("the download address must be https");
        }
        Report report = new Report();
        Path base = out.resolve("m");
        Files.createDirectories(base);
        Path indexFile = base.resolve("index.json");
        Map<String, Object> index = null;
        if (Files.isRegularFile(indexFile)) {
            Map<String, Object> old = Js.parseObject(Files.readString(indexFile, StandardCharsets.UTF_8), indexFile.toString());
            if (!UID.equals(old.get("uid")) || !(old.get("versions") instanceof List<?>)) {
                throw new IllegalArgumentException(indexFile + " is not an index for " + UID);
            }
            index = old;
        }
        if (index == null) {
            index = new LinkedHashMap<>();
            index.put("formatVersion", 1L);
            index.put("uid", UID);
            index.put("name", NAME);
            index.put("versions", new ArrayList<>());
        }
        List<Object> entries = new ArrayList<>((List<Object>) index.get("versions"));
        boolean multi = mcs.size() > 1;
        for (String mc : mcs) {
            String ident = entryId(version, mc, multi);
            byte[] bytes = Js.write(component(version, mc, a, releaseTime, ident)).getBytes(StandardCharsets.UTF_8);
            Path compFile = base.resolve(ident + ".json");
            Fs.write(compFile, bytes);
            report.wrote(compFile, "component " + ident);
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("uid", "net.minecraft");
            req.put("equals", mc);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("version", ident);
            entry.put("type", isRelease(version) ? "release" : "snapshot");
            entry.put("releaseTime", releaseTime);
            entry.put("requires", List.of(req));
            entry.put("recommended", Boolean.FALSE);
            entry.put("sha256", Fs.hex("SHA-256", bytes));
            entries.removeIf(o -> o instanceof Map<?, ?> m && ident.equals(m.get("version")));
            entries.add(entry);
        }
        List<Map<String, Object>> typed = new ArrayList<>();
        for (Object o : entries) {
            if (o instanceof Map<?, ?>) {
                typed.add((Map<String, Object>) o);
            }
        }
        typed.sort(Comparator.comparing((Map<String, Object> e) -> String.valueOf(e.get("version")), PrismMeta::compareVersions).reversed());
        typed.sort(Comparator.comparing((Map<String, Object> e) -> String.valueOf(e.get("releaseTime"))).reversed());
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<String, Object> e : typed) {
            String mc = mcOf(e);
            boolean release = "release".equals(e.get("type"));
            e.put("recommended", release && !seen.contains(mc));
            if (release) {
                seen.add(mc);
            }
        }
        index.put("versions", new ArrayList<Object>(typed));
        Fs.write(indexFile, Js.write(index).getBytes(StandardCharsets.UTF_8));
        report.wrote(indexFile, "version list for " + UID);
        return report;
    }

    public static Artifact describeJar(Path jar, String url) throws IOException {
        if (!Files.isRegularFile(jar) || Files.size(jar) == 0) {
            throw new IOException(jar + " is not a usable jar.");
        }
        return new Artifact(jar.getFileName().toString().replaceAll("[^A-Za-z0-9._+-]", "_"), url, Fs.hex("SHA-1", jar), Fs.hex("SHA-256", jar), Files.size(jar));
    }

    @SuppressWarnings("unchecked")
    static void registerLibrary(Report report, Path data, Path jar, String relPath) throws IOException {
        Path cache = data.resolve("metacache");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", "1");
        root.put("entries", new ArrayList<>());
        if (Files.isRegularFile(cache)) {
            try {
                Map<String, Object> old = Js.parseObject(Files.readString(cache, StandardCharsets.UTF_8), cache.toString());
                if (!"1".equals(old.get("version")) || !(old.get("entries") instanceof List<?>)) {
                    report.warn("Prism's metacache has an unexpected format, so the client jar was not registered in it. Prism may download it itself.");
                    return;
                }
                root = old;
            } catch (IllegalArgumentException e) {
                report.warn("Prism's metacache is not valid JSON, so the client jar was not registered in it. Prism may download it itself.");
                return;
            }
        }
        List<Object> entries = new ArrayList<>((List<Object>) root.get("entries"));
        entries.removeIf(o -> o instanceof Map<?, ?> m && "libraries".equals(m.get("base")) && relPath.equals(m.get("path")));
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("base", "libraries");
        e.put("path", relPath);
        e.put("md5sum", Fs.hex("MD5", jar));
        e.put("etag", "");
        e.put("last_changed_timestamp", Files.getLastModifiedTime(jar).toMillis());
        e.put("eternal", Boolean.TRUE);
        entries.add(e);
        root.put("entries", entries);
        if (Files.isRegularFile(cache)) {
            Fs.copy(cache, OfficialInstall.backupPath(cache));
            report.note("Backed up metacache next to itself.");
        }
        Fs.write(cache, Js.write(root).getBytes(StandardCharsets.UTF_8));
        report.wrote(cache, "Prism cache entry for the client jar (metacache)");
    }
}
