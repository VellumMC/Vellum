package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OfficialInstall {
    public static final String PROFILE_NAME = "Vellum";
    /** The opened packages are reflected into when a mod reload unloads the old game. */
    public static final List<String> JVM_ARGS = List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED",
            "--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED");

    private OfficialInstall() {
    }

    public static String versionId(String version, String mc) {
        return "vellum-" + version + "-" + mc;
    }

    public static String libraryPath(String version) {
        return "net/vellum/vellum-client/" + version + "/vellum-client-" + version + ".jar";
    }

    public static String libraryName(String version) {
        return "net.vellum:vellum-client:" + version;
    }

    static Map<String, Object> versionJson(Pick pick, String mc, String now) {
        Artifact a = pick.client().artifact();
        Map<String, Object> art = new LinkedHashMap<>();
        art.put("path", libraryPath(pick.version()));
        art.put("url", a.url());
        art.put("sha1", a.sha1());
        art.put("size", a.size());
        Map<String, Object> dl = new LinkedHashMap<>();
        dl.put("artifact", art);
        Map<String, Object> lib = new LinkedHashMap<>();
        lib.put("name", libraryName(pick.version()));
        lib.put("downloads", dl);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("game", List.of());
        args.put("jvm", JVM_ARGS);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", versionId(pick.version(), mc));
        v.put("inheritsFrom", mc);
        v.put("type", "release");
        v.put("time", now);
        v.put("releaseTime", now);
        v.put("mainClass", "vellum.launch.ClientMain");
        v.put("arguments", args);
        v.put("libraries", List.of(lib));
        return v;
    }

    public static Report install(Hosts hosts, String userAgent, Pick pick, String mc, Path gameDir, Progress progress)
            throws IOException {
        if (!pick.minecraft().contains(mc)) {
            throw new IllegalArgumentException("Vellum " + pick.version() + " supports Minecraft " + String.join(", ", pick.minecraft())
                    + ", not " + mc + ".");
        }
        Report report = new Report();
        Path profiles = gameDir.resolve("launcher_profiles.json");
        Map<String, Object> root = null;
        if (Files.exists(profiles)) {
            try {
                root = Js.parseObject(Files.readString(profiles, StandardCharsets.UTF_8), profiles.toString());
            } catch (IllegalArgumentException e) {
                throw new IOException(e.getMessage() + ". Nothing was changed. Fix or remove the file and try again.", e);
            }
            if (root.get("profiles") != null && !(root.get("profiles") instanceof Map)) {
                throw new IOException(profiles + " has an unexpected profiles entry. Nothing was changed.");
            }
        }
        Files.createDirectories(gameDir);
        String id = versionId(pick.version(), mc);
        Path vanilla = gameDir.resolve("versions").resolve(mc).resolve(mc + ".json");
        if (!Files.isRegularFile(vanilla)) {
            report.warn("Minecraft " + mc + " is not in this game folder yet. Start the official launcher once with Minecraft " + mc
                    + " (Play, then close the game) before using the Vellum profile.");
        }

        progress.update("Writing the client jar", 0.05);
        Path jar = gameDir.resolve("libraries").resolve(libraryPath(pick.version()));
        if (Fs.sameContent(jar, pick.client().artifact().sha256())) {
            report.skipped("client jar already present: " + jar);
        } else {
            pick.client().writeTo(jar, hosts, userAgent, (m, f) -> progress.update(m, 0.05 + 0.85 * f));
            report.wrote(jar, "client jar");
        }

        Path verFile = gameDir.resolve("versions").resolve(id).resolve(id + ".json");
        String now = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx").format(java.time.OffsetDateTime.now());
        String existing = Files.isRegularFile(verFile) ? Files.readString(verFile, StandardCharsets.UTF_8) : null;
        Map<String, Object> ver = versionJson(pick, mc, now);
        if (existing != null) {
            try {
                Map<String, Object> old = Js.parseObject(existing, verFile.toString());
                ver.put("time", old.getOrDefault("time", now));
                ver.put("releaseTime", old.getOrDefault("releaseTime", now));
            } catch (IllegalArgumentException ignored) {
            }
        }
        String verText = Js.write(ver);
        if (verText.equals(existing)) {
            report.skipped("version file already up to date: " + verFile);
        } else {
            Fs.write(verFile, verText.getBytes(StandardCharsets.UTF_8));
            report.wrote(verFile, "version file");
        }
        progress.update("Updating launcher_profiles.json", 0.95);
        updateProfiles(report, profiles, root, id);
        progress.update("Done", 1.0);
        return report;
    }

    @SuppressWarnings("unchecked")
    static void updateProfiles(Report report, Path file, Map<String, Object> root, String versionId) throws IOException {
        boolean existed = root != null;
        Map<String, Object> top = root == null ? new LinkedHashMap<>() : root;
        Map<String, Object> profiles = top.get("profiles") instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
        String key = null;
        for (Map.Entry<String, Object> e : profiles.entrySet()) {
            if (e.getValue() instanceof Map<?, ?> p && PROFILE_NAME.equals(p.get("name"))) {
                key = e.getKey();
                break;
            }
        }
        String now = Instant.now().toString();
        if (key == null) {
            key = "vellum";
            for (int i = 2; profiles.containsKey(key); i++) {
                key = "vellum-" + i;
            }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("created", now);
            p.put("icon", "Furnace");
            p.put("lastUsed", now);
            p.put("lastVersionId", versionId);
            p.put("name", PROFILE_NAME);
            p.put("type", "custom");
            profiles.put(key, p);
        } else {
            Map<String, Object> p = new LinkedHashMap<>((Map<String, Object>) profiles.get(key));
            p.put("lastVersionId", versionId);
            profiles.put(key, p);
        }
        top.put("profiles", profiles);
        if (!top.containsKey("version") && !existed) {
            top.put("version", 3L);
        }
        String text = Js.write(top);
        if (existed) {
            String old = Files.readString(file, StandardCharsets.UTF_8);
            if (old.equals(text)) {
                report.skipped("profile \"" + PROFILE_NAME + "\" already up to date in " + file);
                return;
            }
            Path backup = backupPath(file);
            Fs.copy(file, backup);
            report.note("Backed up launcher_profiles.json to " + backup);
        }
        Fs.write(file, text.getBytes(StandardCharsets.UTF_8));
        report.wrote(file, "launcher profile \"" + PROFILE_NAME + "\" in launcher_profiles.json");
    }

    static Path backupPath(Path file) {
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").format(LocalDateTime.now());
        Path p = file.resolveSibling(file.getFileName() + ".vellum-backup-" + stamp);
        for (int i = 2; Files.exists(p); i++) {
            p = file.resolveSibling(file.getFileName() + ".vellum-backup-" + stamp + "-" + i);
        }
        return p;
    }

    public static List<Path> backups(Path gameDir) throws IOException {
        List<Path> out = new ArrayList<>();
        if (Files.isDirectory(gameDir)) {
            try (var s = Files.list(gameDir)) {
                s.filter(p -> p.getFileName().toString().startsWith("launcher_profiles.json.vellum-backup-")).sorted().forEach(out::add);
            }
        }
        return out;
    }
}
