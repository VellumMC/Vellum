import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.vellum.ModMetadataImpl;
import vellum.auto.ModList;
import vellum.auto.ReloadRequest;

public class ModMenuTest {
    static ModLoader.Cand mod(String id, String extra) throws Exception {
        ModMetadataImpl meta = ModMetadataImpl.parse("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.2.0\"" + extra + "}");
        return new ModLoader.Cand(Path.of(id + ".jar"), "", meta, id + ".jar", null);
    }

    static ModContainer container(String id, String name, boolean nested) {
        return container(id, name, nested, "");
    }

    static ModContainer container(String id, String name, boolean nested, String extra) {
        ClassLoader cl = ModMenuTest.class.getClassLoader();
        ModMetadataImpl real;
        try {
            real = ModMetadataImpl.parse("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1\",\"name\":\"" + name + "\"" + extra + "}");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        ModMetadata meta = real;
        return (ModContainer) Proxy.newProxyInstance(cl, new Class<?>[]{ModContainer.class},
                (p, m, a) -> m.getName().equals("getMetadata") ? meta : nested ? Optional.of(p) : Optional.empty());
    }

    public static void main(String[] args) {
        MixinTestSupport.run("mod menu is replaced", () -> {
            List<ModLoader.Cand> all = new ArrayList<>(List.of(mod("modmenu", ""),
                    mod("wants", ",\"depends\":{\"modmenu\":\">=1.0.0\"}")));
            ByteArrayOutputStream log = new ByteArrayOutputStream();
            List<ModLoader.Cand> chosen = ModLoader.resolve(all, "client", new PrintStream(log, true));
            MixinTestSupport.eq("only the other mod loads", List.of("wants"), chosen.stream().map(c -> c.meta().getId()).toList());
            MixinTestSupport.check("the log says why", log.toString().contains("Mod Menu is not loaded"));
            return null;
        });
        MixinTestSupport.run("installed mods", () -> {
            List<ModContainer> list = ModList.installed(List.of(container("minecraft", "Minecraft", false), container("b", "beta", false),
                    container("inner", "Inner", true), container("a", "Alpha", false), container("java", "Java", false),
                    container("fabricloader", "Fabric Loader", false)));
            MixinTestSupport.eq("sorted, without built-ins and bundled mods", List.of("a", "b"),
                    list.stream().map(m -> m.getMetadata().getId()).toList());
            return null;
        });
        MixinTestSupport.run("libraries and children stay out of the list", () -> {
            List<ModContainer> pool = List.of(container("lib", "Lib", false, ",\"custom\":{\"modmenu\":{\"badges\":[\"library\"]}}"),
                    container("kid", "Kid", false, ",\"custom\":{\"modmenu\":{\"parent\":\"fabric-api\"}}"),
                    container("fabric-api", "Fabric API", false), container("fabric-resource-loader-v1", "Fabric Resource Loader", false),
                    container("cloth", "Cloth Config API", false), container("kotlin", "Some Kotlin Library", false),
                    container("zoomify", "Zoomify", false, ",\"custom\":{\"modmenu\":{\"badges\":[\"client\"]}}"),
                    container("plain", "Plain", false), container("inner", "Inner Lib", true),
                    container("org_quiltmc_parsers_gson", "gson", false), container("io_github_douira_glsl-transformer", "glsl-transformer", false),
                    container("wrapped", "Wrapped", false, ",\"custom\":{\"fabric-loom:generated\":true}"));
            MixinTestSupport.eq("only real mods", List.of("plain", "zoomify"), ModList.installed(pool).stream().map(m -> m.getMetadata().getId()).toList());
            MixinTestSupport.eq("the libraries are kept apart", List.of("cloth", "fabric-api", "fabric-resource-loader-v1", "io_github_douira_glsl-transformer", "kid", "kotlin", "lib",
                    "org_quiltmc_parsers_gson", "wrapped").stream().sorted().toList(),
                    ModList.libraries(pool).stream().map(m -> m.getMetadata().getId()).sorted().toList());
            return null;
        });
        MixinTestSupport.run("reload from the menu", () -> {
            ReloadRequest.request(ReloadRequest.menu());
            MixinTestSupport.eq("kind", "menu", ReloadRequest.take().kind());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
