import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import vellum.auto.AutoConfig;
import vellum.auto.FileServer;
import vellum.auto.Installer;
import vellum.auto.Manifest;

public class ServerPackTest {
    static void zip(Path out, Map<String, String> entries) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(out))) {
            for (var e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
    }

    public static void main(String[] args) {
        MixinTestSupport.run("a server hands out a pack file and the client imports it", () -> {
            Path tmp = Files.createTempDirectory("serverpack");
            Path modpack = Files.createDirectories(tmp.resolve("modpack"));
            Path mods = Files.createDirectories(modpack.resolve("mods"));
            Files.writeString(mods.resolve("single.jar"), "single");
            Files.writeString(modpack.resolve("icon.png"), "not a pack");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("mmc-pack.json", "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"26.3\"},{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"1\"}]}");
            e.put(".minecraft/mods/packed.jar", "packed");
            zip(modpack.resolve("server.zip"), e);
            Manifest m = Manifest.scan(mods, modpack, "demo");
            MixinTestSupport.eq("jars and the pack file", List.of("server.zip", "single.jar"), m.entries().stream().map(Manifest.Entry::name).toList());
            MixinTestSupport.check("a pack file is not read from the mods folder", Manifest.scan(mods, "demo").entries().size() == 1);
            try (FileServer server = new FileServer(mods, modpack, "demo")) {
                int port = server.start(0);
                AutoConfig on = new AutoConfig(false, 0, false, "", true, "always", 64L << 20, 400);
                Path packs = Files.createDirectories(tmp.resolve("packs"));
                Path profile = packs.resolve("0123456789abcdef");
                Manifest got = Installer.fetchManifest("127.0.0.1", port, m.hash(), on);
                Installer.Plan plan = Installer.plan(got, profile);
                MixinTestSupport.eq("both are downloaded", 2, plan.download().size());
                Installer.install("127.0.0.1", port, plan, profile, s -> {
                });
                MixinTestSupport.eq("the single jar", "single", Files.readString(profile.resolve("mods/single.jar")));
                MixinTestSupport.eq("the packed jar", "packed", Files.readString(profile.resolve("mods/packed.jar")));
                MixinTestSupport.eq("manifest recorded", m.hash(), Installer.installedManifest(profile));
                MixinTestSupport.check("nothing left to do", Installer.plan(got, profile).upToDate());
                Files.delete(modpack.resolve("server.zip"));
                Manifest next = Installer.fetchManifest("127.0.0.1", port, Manifest.scan(mods, modpack, "demo").hash(), on);
                Installer.Plan p2 = Installer.plan(next, profile);
                MixinTestSupport.eq("the dropped pack is removed", List.of("server.zip"), p2.remove());
                Installer.install("127.0.0.1", port, p2, profile, s -> {
                });
                MixinTestSupport.check("its mods go with it", !Files.exists(profile.resolve("mods/packed.jar")) && Files.exists(profile.resolve("mods/single.jar")));
            }
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
