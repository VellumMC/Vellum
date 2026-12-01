import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import vellum.auto.Packs;
import vellum.pack.PackImport;

public class PackImportTest {
    static Path zip(Path dir, String name, Map<String, String> entries) throws Exception {
        Path out = dir.resolve(name);
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(out))) {
            for (var e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out;
    }

    static final String PRISM = "{\"formatVersion\":1,\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"26.3\"},"
            + "{\"uid\":\"net.fabricmc.fabric-loader\",\"version\":\"0.19.0\"}]}";

    public static void main(String[] args) {
        MixinTestSupport.run("a prism zip becomes a pack folder", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("mmc-pack.json", PRISM);
            e.put("instance.cfg", "InstanceType=OneSix\nname=My Pack\n");
            e.put(".minecraft/mods/a.jar", "aaa");
            e.put(".minecraft/config/a.toml", "x=1");
            e.put(".minecraft/saves/world/level.dat", "no");
            e.put(".minecraft/options.txt", "no");
            Path file = zip(tmp, "p.zip", e);
            MixinTestSupport.eq("kind", PackImport.Kind.PRISM, PackImport.kind(file));
            PackImport.Result r = PackImport.importFile(file, tmp.resolve("packs"), null, (m, f) -> {
            }, new AtomicBoolean());
            MixinTestSupport.eq("name", "My Pack", r.name());
            MixinTestSupport.check("the mod arrived", Files.isRegularFile(r.dir().resolve("mods/a.jar")));
            MixinTestSupport.check("the config arrived", Files.isRegularFile(r.dir().resolve("config/a.toml")));
            MixinTestSupport.check("worlds and options stay out", !Files.exists(r.dir().resolve("saves")) && !Files.exists(r.dir().resolve("options.txt")));
            MixinTestSupport.eq("pack.json name", "My Pack", Packs.meta(r.dir()).get("name"));
            Files.writeString(r.dir().resolve("mods/own.jar"), "kept");
            PackImport.clear(r.dir());
            MixinTestSupport.check("clear removes imported files only", !Files.exists(r.dir().resolve("mods/a.jar")) && Files.exists(r.dir().resolve("mods/own.jar")));
            return null;
        });
        MixinTestSupport.run("a curseforge zip keeps its overrides and reports the listed mods", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("manifest.json", "{\"manifestType\":\"minecraftModpack\",\"name\":\"CF Pack\",\"overrides\":\"overrides\","
                    + "\"minecraft\":{\"version\":\"26.3\",\"modLoaders\":[{\"id\":\"fabric-0.19.0\",\"primary\":true}]},"
                    + "\"files\":[{\"projectID\":1,\"fileID\":2,\"required\":true},{\"projectID\":3,\"fileID\":4,\"required\":true}]}");
            e.put("overrides/mods/b.jar", "bbb");
            Path file = zip(tmp, "cf.zip", e);
            PackImport.Result r = PackImport.importFile(file, tmp.resolve("packs"), "abc123", (m, f) -> {
            }, new AtomicBoolean());
            MixinTestSupport.eq("id as asked", "abc123", r.id());
            MixinTestSupport.check("the bundled mod arrived", Files.isRegularFile(r.dir().resolve("mods/b.jar")));
            MixinTestSupport.check("the note names the missing mods", r.notes().size() == 1 && r.notes().get(0).startsWith("2 mods"));
            return null;
        });
        MixinTestSupport.run("a modrinth pack with odd paths outside the pack folders still imports", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("modrinth.index.json", "{\"formatVersion\":1,\"game\":\"minecraft\",\"name\":\"Odd\",\"versionId\":\"1\","
                    + "\"files\":[],\"dependencies\":{\"minecraft\":\"26.3\",\"fabric-loader\":\"0.20.1\"}}");
            e.put("overrides/mods/a.jar", "aaa");
            e.put("overrides/baritone/82.22.145.28:25565/minecraft/overworld_384/cache/r.-1.-1.bcr", "cache");
            e.put("overrides/saves/world/level.dat", "world");
            Path file = zip(tmp, "odd.mrpack", e);
            PackImport.Result r = PackImport.importFile(file, tmp.resolve("packs"), null, (m, f) -> {
            }, new AtomicBoolean());
            MixinTestSupport.check("the mod arrived", Files.isRegularFile(r.dir().resolve("mods/a.jar")));
            MixinTestSupport.check("the odd folder stayed out", !Files.exists(r.dir().resolve("baritone")) && !Files.exists(r.dir().resolve("saves")));
            e.put("overrides/mods/bad:name.jar", "x");
            try {
                PackImport.importFile(zip(tmp, "bad.mrpack", e), tmp.resolve("packs2"), null, (m, f) -> {
                }, new AtomicBoolean());
                MixinTestSupport.check("a bad path inside a pack folder is still refused", false);
            } catch (java.io.IOException ex) {
                MixinTestSupport.check("a bad path inside a pack folder is still refused", ex.getMessage().contains("unsafe"));
            }
            return null;
        });
        MixinTestSupport.run("a pack for another loader is refused", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("mmc-pack.json", "{\"components\":[{\"uid\":\"net.minecraftforge\",\"version\":\"1\"}]}");
            e.put(".minecraft/mods/a.jar", "aaa");
            Path file = zip(tmp, "f.zip", e);
            try {
                PackImport.importFile(file, tmp.resolve("packs"), null, (m, f) -> {
                }, new AtomicBoolean());
                MixinTestSupport.check("refused", false);
            } catch (java.io.IOException ex) {
                MixinTestSupport.check("refused: " + ex.getMessage(), ex.getMessage().contains("forge"));
            }
            return null;
        });
        MixinTestSupport.run("paths that escape the pack are refused", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Map<String, String> e = new LinkedHashMap<>();
            e.put("mmc-pack.json", PRISM);
            e.put(".minecraft/mods/../../evil.jar", "x");
            Path file = zip(tmp, "evil.zip", e);
            try {
                PackImport.importFile(file, tmp.resolve("packs"), null, (m, f) -> {
                }, new AtomicBoolean());
                MixinTestSupport.check("refused", false);
            } catch (java.io.IOException ex) {
                MixinTestSupport.check("refused", true);
            }
            MixinTestSupport.check("nothing escaped", !Files.exists(tmp.resolve("evil.jar")));
            return null;
        });
        MixinTestSupport.run("a file that is not a modpack is refused", () -> {
            Path tmp = Files.createTempDirectory("packimport");
            Path file = zip(tmp, "x.zip", Map.of("readme.txt", "hi"));
            try {
                PackImport.kind(file);
                MixinTestSupport.check("refused", false);
            } catch (java.io.IOException ex) {
                MixinTestSupport.check("refused", true);
            }
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
