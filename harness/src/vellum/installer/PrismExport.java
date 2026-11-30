package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PrismExport {
    public static final String COMPONENT_FILE = "net.vellum.json";

    private PrismExport() {
    }

    public static String jarName(String version) {
        return "vellum-client-" + version + ".jar";
    }

    static Map<String, Object> component(Pick pick, String mc) {
        Artifact a = pick.client().artifact();
        String path = OfficialInstall.libraryPath(pick.version());
        Map<String, Object> art = new LinkedHashMap<>();
        art.put("path", path);
        art.put("url", a.url());
        art.put("sha1", a.sha1());
        art.put("size", a.size());
        Map<String, Object> dl = new LinkedHashMap<>();
        dl.put("artifact", art);
        Map<String, Object> lib = new LinkedHashMap<>();
        lib.put("name", OfficialInstall.libraryName(pick.version()));
        lib.put("MMC-hint", "local");
        lib.put("MMC-filename", jarName(pick.version()));
        lib.put("downloads", dl);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("formatVersion", 1L);
        c.put("uid", "net.vellum");
        c.put("name", "Vellum");
        c.put("version", pick.version());
        c.put("order", 10L);
        c.put("mcVersion", mc);
        c.put("mainClass", "vellum.launch.ClientMain");
        c.put("+jvmArgs", OfficialInstall.JVM_ARGS);
        c.put("libraries", List.of(lib));
        return c;
    }

    public static List<String> steps(String version, Path out) {
        return List.of(
                "1. In Prism Launcher, open the instance (Minecraft version matching the one you chose) and choose Edit.",
                "2. Open the Version page and click Import Components, then pick " + out.resolve(COMPONENT_FILE) + ".",
                "3. Open the instance's libraries folder (Version page, Open Libraries Folder) and copy " + out.resolve(jarName(version))
                        + " into it.",
                "4. Start the instance.");
    }

    public static Report export(Hosts hosts, String userAgent, Pick pick, String mc, Path out, Progress progress) throws IOException {
        if (!pick.minecraft().contains(mc)) {
            throw new IllegalArgumentException("Vellum " + pick.version() + " supports Minecraft " + String.join(", ", pick.minecraft())
                    + ", not " + mc + ".");
        }
        Report report = new Report();
        Files.createDirectories(out);
        Path jar = out.resolve(jarName(pick.version()));
        if (Fs.sameContent(jar, pick.client().artifact().sha256())) {
            report.skipped("client jar already present: " + jar);
        } else {
            pick.client().writeTo(jar, hosts, userAgent, (m, f) -> progress.update(m, 0.9 * f));
            report.wrote(jar, "client jar");
        }
        Path json = out.resolve(COMPONENT_FILE);
        Fs.write(json, Js.write(component(pick, mc)).getBytes(StandardCharsets.UTF_8));
        report.wrote(json, "Prism component");
        for (String s : steps(pick.version(), out)) {
            report.note(s);
        }
        progress.update("Done", 1.0);
        return report;
    }
}
