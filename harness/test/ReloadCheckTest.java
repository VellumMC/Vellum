import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import vellum.auto.ReloadRequest;

public class ReloadCheckTest {
    static void mod(Path dir, String id, String depends) throws Exception {
        Files.createDirectories(dir);
        try (OutputStream out = Files.newOutputStream(dir.resolve(id + ".jar")); JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new ZipEntry("fabric.mod.json"));
            jar.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\",\"depends\":{" + depends + "}}").getBytes());
        }
    }

    public static void main(String[] args) {
        MixinTestSupport.run("reload check", () -> {
            Path base = Files.createTempDirectory("check");
            System.setProperty("vellum.mods", base.resolve("mods").toString());
            MixinTestSupport.check("no mods folder is fine", ModLoader.problems(null) == null);
            mod(base.resolve("mods"), "lith", "\"mixinextras\":\">=0.5.5\"");
            MixinTestSupport.eq("MixinExtras counts as present", null, ModLoader.problems(null));
            mod(base.resolve("pack/mods"), "needy", "\"absent\":\"*\"");
            String problem = ModLoader.problems(base.resolve("pack"));
            MixinTestSupport.check("a pack with a missing dependency is refused", problem != null && problem.contains("needy")
                    && problem.contains("absent"));
            MixinTestSupport.eq("the mods in use are still fine", null, ModLoader.problems(null));
            ReloadRequest.checkWith(ModLoader::problems);
            MixinTestSupport.check("the game can ask", ReloadRequest.check(base.resolve("pack")) != null);
            System.clearProperty("vellum.mods");
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
