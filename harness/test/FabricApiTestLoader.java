import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.EntrypointException;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.vellum.ModMetadataImpl;
import net.fabricmc.loader.vellum.VellumLoader;

public class FabricApiTestLoader {
    interface Body {
        void run() throws Throwable;
    }

    static final String SAMPLE_ONE = """
            {
              "schemaVersion": 1,
              "id": "sample-one",
              "version": "1.4.0+mc26.1",
              "name": "Sample One",
              "description": "First sample.",
              "authors": ["Alice", {"name": "Bob", "contact": {"homepage": "https://bob.example"}}],
              "contributors": ["Carol"],
              "contact": {"homepage": "https://one.example", "sources": "https://git.example/one"},
              "license": "MIT",
              "icon": "assets/sample-one/icon.png",
              "environment": "*",
              "entrypoints": {
                "main": ["a.B"],
                "client": [{"value": "a.C::init", "adapter": "default"}]
              },
              "mixins": [{"config": "x.client.mixins.json", "environment": "client"}, "x.common.mixins.json"],
              "accessWidener": "sample-one.accesswidener",
              "depends": {"fabricloader": ">=0.16", "minecraft": ">=26.1 <27", "java": ">=25"},
              "recommends": {"other": "*"},
              "suggests": {"third": ["1.x", ">=3"]},
              "conflicts": {"bad": "<1"},
              "breaks": {"worse": "~1.2"},
              "custom": {"modmenu": {"links": {"x": "y"}, "badges": ["library", "client"], "n": 3, "on": true, "none": null}},
              "jars": [{"file": "META-INF/jars/inner.jar"}]
            }
            """;

    static final String SAMPLE_TWO = """
            {
              "schemaVersion": 1,
              "id": "sample_two",
              "version": "24w14a",
              "provides": ["alias-two", "alias_three"],
              "environment": "server",
              "icon": {"16": "i16.png", "64": "i64.png", "256": "i256.png"},
              "license": ["MIT", "Apache-2.0"],
              "languageAdapters": {"kotlin": "x.KotlinAdapter"},
              "entrypoints": {"main": "a.Single", "server": [{"value": "a.D::go"}]},
              "mixins": ["only.mixins.json"]
            }
            """;

    static void write(Path jar, Map<String, String> files) throws Exception {
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (var e : files.entrySet()) {
                out.putNextEntry(new JarEntry(e.getKey()));
                out.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    static VellumLoader.ModSpec spec(Path jar, String json, ClassLoader loader) {
        return new VellumLoader.ModSpec(jar, json, loader);
    }

    static VellumLoader loader(List<VellumLoader.ModSpec> specs) throws Exception {
        Path base = Files.createTempDirectory("fabricapi");
        return new VellumLoader(EnvType.CLIENT, base.resolve("game"), base.resolve("game/config"), "26.1.2", specs);
    }

    static boolean throwsOf(Class<? extends Throwable> type, Body body) {
        try {
            body.run();
            return false;
        } catch (Throwable t) {
            return type.isInstance(t);
        }
    }

    static WeakReference<ClassLoader> installAndClear() throws Exception {
        Path dir = MixinTestSupport.compile(MixinTestSupport.sources("gc.Probe", "package gc; public class Probe {}"));
        var cl = new URLClassLoader(new URL[]{dir.toUri().toURL()}, FabricApiTestLoader.class.getClassLoader());
        Class.forName("gc.Probe", true, cl);
        VellumLoader.install(loader(List.of(spec(dir, "{\"id\":\"gcmod\",\"version\":\"1\"}", cl))));
        WeakReference<ClassLoader> ref = new WeakReference<>(cl);
        VellumLoader.clear();
        return ref;
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("metadata sample one", () -> {
            var m = ModMetadataImpl.parse(SAMPLE_ONE);
            MixinTestSupport.eq("id", "sample-one", m.getId());
            MixinTestSupport.eq("version", "1.4.0+mc26.1", m.getVersion().getFriendlyString());
            MixinTestSupport.eq("name", "Sample One", m.getName());
            MixinTestSupport.eq("description", "First sample.", m.getDescription());
            MixinTestSupport.eq("type", "fabric", m.getType());
            MixinTestSupport.eq("schema", 1, m.schemaVersion());
            MixinTestSupport.eq("environment", ModEnvironment.UNIVERSAL, m.getEnvironment());
            MixinTestSupport.eq("authors", List.of("Alice", "Bob"), m.getAuthors().stream().map(p -> p.getName()).toList());
            var bob = List.copyOf(m.getAuthors()).get(1);
            MixinTestSupport.eq("author contact", "https://bob.example", bob.getContact().get("homepage").orElse(null));
            MixinTestSupport.check("author without contact", List.copyOf(m.getAuthors()).get(0).getContact().asMap().isEmpty());
            MixinTestSupport.eq("contributors", 1, m.getContributors().size());
            MixinTestSupport.eq("contact", "https://git.example/one", m.getContact().get("sources").orElse(null));
            MixinTestSupport.eq("contact map", 2, m.getContact().asMap().size());
            MixinTestSupport.eq("license", List.of("MIT"), List.copyOf(m.getLicense()));
            MixinTestSupport.eq("icon any size", "assets/sample-one/icon.png", m.getIconPath(128).orElse(null));
            MixinTestSupport.eq("depends count", 3, m.getDepends().size());
            MixinTestSupport.eq("recommends count", 1, m.getRecommends().size());
            MixinTestSupport.eq("suggests count", 1, m.getSuggests().size());
            MixinTestSupport.eq("conflicts count", 1, m.getConflicts().size());
            MixinTestSupport.eq("breaks count", 1, m.getBreaks().size());
            MixinTestSupport.eq("all deps", 7, m.getDependencies().size());
            ModDependency mc = m.getDepends().stream().filter(d -> d.getModId().equals("minecraft")).findFirst().get();
            MixinTestSupport.eq("dep kind", ModDependency.Kind.DEPENDS, mc.getKind());
            MixinTestSupport.check("dep matches", mc.matches(Version.parse("26.1.2")) && !mc.matches(Version.parse("27.0")));
            MixinTestSupport.eq("dep interval count", 1, mc.getVersionIntervals().size());
            MixinTestSupport.eq("dep requirement count", 1, mc.getVersionRequirements().size());
            ModDependency third = m.getSuggests().iterator().next();
            MixinTestSupport.check("or requirements", third.matches(Version.parse("1.7")) && third.matches(Version.parse("3.1"))
                    && !third.matches(Version.parse("2.0")));
            MixinTestSupport.eq("or intervals", 2, third.getVersionIntervals().size());
            ModDependency loader = m.getDepends().stream().filter(d -> d.getModId().equals("fabricloader")).findFirst().get();
            MixinTestSupport.check("fabricloader dep", loader.matches(Version.parse("0.19.5")) && !loader.matches(Version.parse("0.15")));
            MixinTestSupport.check("breaks flags", !ModDependency.Kind.BREAKS.isPositive() && !ModDependency.Kind.BREAKS.isSoft());
            MixinTestSupport.eq("kind parse", ModDependency.Kind.CONFLICTS, ModDependency.Kind.parse("conflicts"));

            MixinTestSupport.check("custom contains", m.containsCustomValue("modmenu") && m.containsCustomElement("modmenu"));
            MixinTestSupport.check("custom absent", !m.containsCustomValue("nope") && m.getCustomValue("nope") == null);
            CustomValue modmenu = m.getCustomValue("modmenu");
            MixinTestSupport.eq("custom type", CustomValue.CvType.OBJECT, modmenu.getType());
            var links = modmenu.getAsObject().get("links").getAsObject();
            MixinTestSupport.eq("custom link", "y", links.get("x").getAsString());
            MixinTestSupport.eq("custom size", 1, links.size());
            MixinTestSupport.check("custom containsKey", links.containsKey("x") && !links.containsKey("z"));
            var badges = modmenu.getAsObject().get("badges").getAsArray();
            MixinTestSupport.eq("custom array", "client", badges.get(1).getAsString());
            MixinTestSupport.eq("custom array size", 2, badges.size());
            MixinTestSupport.eq("custom number", 3L, modmenu.getAsObject().get("n").getAsNumber());
            MixinTestSupport.eq("custom boolean", true, modmenu.getAsObject().get("on").getAsBoolean());
            MixinTestSupport.eq("custom null", CustomValue.CvType.NULL, modmenu.getAsObject().get("none").getType());
            int seen = 0;
            for (var e : modmenu.getAsObject()) {
                seen += e.getKey().isEmpty() ? 0 : 1;
            }
            MixinTestSupport.eq("custom object iteration", 5, seen);
            MixinTestSupport.check("custom wrong cast", throwsOf(ClassCastException.class, () -> modmenu.getAsString()));

            MixinTestSupport.eq("entrypoint keys", List.of("main", "client"), List.copyOf(m.entrypoints().keySet()));
            MixinTestSupport.eq("main decl", "a.B", m.entrypoints().get("main").get(0).value());
            MixinTestSupport.eq("main adapter default", "default", m.entrypoints().get("main").get(0).adapter());
            MixinTestSupport.eq("client decl", "a.C::init", m.entrypoints().get("client").get(0).value());
            MixinTestSupport.eq("mixin count", 2, m.mixinConfigs().size());
            MixinTestSupport.eq("mixin config", "x.client.mixins.json", m.mixinConfigs().get(0).config());
            MixinTestSupport.eq("mixin env", ModEnvironment.CLIENT, m.mixinConfigs().get(0).environment());
            MixinTestSupport.eq("string mixin env", ModEnvironment.UNIVERSAL, m.mixinConfigs().get(1).environment());
            MixinTestSupport.eq("access widener", "sample-one.accesswidener", m.accessWidener());
            MixinTestSupport.eq("jars", List.of("META-INF/jars/inner.jar"), m.jars());
            return null;
        });
        MixinTestSupport.run("metadata sample two", () -> {
            var m = ModMetadataImpl.parse(SAMPLE_TWO);
            MixinTestSupport.eq("id", "sample_two", m.getId());
            MixinTestSupport.eq("name defaults to id", "sample_two", m.getName());
            MixinTestSupport.eq("description defaults empty", "", m.getDescription());
            MixinTestSupport.eq("string version", "24w14a", m.getVersion().getFriendlyString());
            MixinTestSupport.eq("provides", List.of("alias-two", "alias_three"), List.copyOf(m.getProvides()));
            MixinTestSupport.eq("environment", ModEnvironment.SERVER, m.getEnvironment());
            MixinTestSupport.check("environment matches", m.getEnvironment().matches(EnvType.SERVER)
                    && !m.getEnvironment().matches(EnvType.CLIENT));
            MixinTestSupport.eq("license list", List.of("MIT", "Apache-2.0"), List.copyOf(m.getLicense()));
            MixinTestSupport.eq("icon exact", "i64.png", m.getIconPath(64).orElse(null));
            MixinTestSupport.eq("icon rounds up", "i64.png", m.getIconPath(20).orElse(null));
            MixinTestSupport.eq("icon smallest", "i16.png", m.getIconPath(1).orElse(null));
            MixinTestSupport.eq("icon falls back to largest", "i256.png", m.getIconPath(1000).orElse(null));
            MixinTestSupport.check("no icon", ModMetadataImpl.parse("{\"id\":\"a\",\"version\":\"1\"}").getIconPath(16).isEmpty());
            MixinTestSupport.check("empty collections", m.getAuthors().isEmpty() && m.getDependencies().isEmpty()
                    && m.getCustomValues().isEmpty() && m.getContact().asMap().isEmpty());
            MixinTestSupport.eq("single string entrypoint", "a.Single", m.entrypoints().get("main").get(0).value());
            MixinTestSupport.eq("object entrypoint without adapter", "default", m.entrypoints().get("server").get(0).adapter());
            MixinTestSupport.eq("language adapters", Map.of("kotlin", "x.KotlinAdapter"), m.languageAdapters());
            MixinTestSupport.eq("string mixin", "only.mixins.json", m.mixinConfigs().get(0).config());
            MixinTestSupport.check("no access widener", m.accessWidener() == null);
            MixinTestSupport.check("no jars", m.jars().isEmpty());
            return null;
        });
        MixinTestSupport.run("metadata errors", () -> {
            for (String bad : List.of("{}", "{\"id\":\"a\"}", "{\"version\":\"1\"}", "{\"id\":\"a\",\"version\":\"\"}",
                    "[1]", "not json", "{\"id\":\"a\",\"version\":\"1\",\"environment\":\"both\"}",
                    "{\"id\":\"a\",\"version\":\"1\",\"depends\":{\"b\":\">=\"}}",
                    "{\"id\":\"a\",\"version\":\"1\",\"entrypoints\":[]}",
                    "{\"id\":\"a\",\"version\":\"1\",\"mixins\":[1]}")) {
                MixinTestSupport.check("rejects " + bad, throwsOf(ModMetadataImpl.ParseException.class, () -> ModMetadataImpl.parse(bad)));
            }
            var lenient = ModMetadataImpl.parse("{\"id\":\"a\",\"version\":\"1\",\"extra\":{\"x\":1},\"name\":null,\"contact\":null}");
            MixinTestSupport.eq("null name defaults", "a", lenient.getName());
            return null;
        });
        MixinTestSupport.run("loader basics and lookup", () -> {
            Path base = Files.createTempDirectory("fabricapi");
            Path jarOne = base.resolve("one.jar");
            write(jarOne, Map.of("fabric.mod.json", SAMPLE_ONE, "assets/sample-one/icon.png", "PNG", "data/x/y.txt", "hello"));
            Path dirTwo = Files.createDirectories(base.resolve("two"));
            Files.writeString(dirTwo.resolve("fabric.mod.json"), SAMPLE_TWO);
            var l = new VellumLoader(EnvType.SERVER, base.resolve("game"), base.resolve("game/config"), "26.1.2",
                    List.of(spec(jarOne, SAMPLE_ONE, null), spec(dirTwo, SAMPLE_TWO, null)));
            MixinTestSupport.eq("env", EnvType.SERVER, l.getEnvironmentType());
            MixinTestSupport.eq("raw version", "26.1.2", l.getRawGameVersion());
            MixinTestSupport.check("not development", !l.isDevelopmentEnvironment());
            MixinTestSupport.check("no game instance", l.getGameInstance() == null);
            MixinTestSupport.eq("launch args", 0, l.getLaunchArguments(true).length);
            MixinTestSupport.eq("launch args unsanitized", 0, l.getLaunchArguments(false).length);
            MixinTestSupport.eq("game dir", base.resolve("game").toAbsolutePath().normalize(), l.getGameDir());
            MixinTestSupport.eq("game directory file", l.getGameDir().toFile(), l.getGameDirectory());
            MixinTestSupport.eq("config dir", l.getConfigDir().toFile(), l.getConfigDirectory());
            MixinTestSupport.eq("config dir path", base.resolve("game/config").toAbsolutePath().normalize(), l.getConfigDir());
            MixinTestSupport.eq("mod count with virtual", 5, l.getAllMods().size());
            MixinTestSupport.check("is loaded", l.isModLoaded("sample-one") && l.isModLoaded("sample_two"));
            MixinTestSupport.check("not loaded", !l.isModLoaded("nope") && l.getModContainer("nope").isEmpty());
            MixinTestSupport.check("provided id", l.isModLoaded("alias-two") && l.isModLoaded("alias_three"));
            MixinTestSupport.eq("provided lookup", "sample_two", l.getModContainer("alias-two").get().getMetadata().getId());
            MixinTestSupport.eq("order", List.of("minecraft", "java", "fabricloader", "sample-one", "sample_two"),
                    l.getAllMods().stream().map(c -> c.getMetadata().getId()).toList());

            ModContainer mc = l.getModContainer("minecraft").get();
            MixinTestSupport.eq("minecraft version", "26.1.2", mc.getMetadata().getVersion().getFriendlyString());
            MixinTestSupport.check("minecraft no paths", mc.getRootPaths().isEmpty() && mc.getOrigin().getPaths().isEmpty());
            MixinTestSupport.check("minecraft root throws", throwsOf(UnsupportedOperationException.class, () -> mc.getRootPath()));
            MixinTestSupport.check("minecraft findPath empty", mc.findPath("x").isEmpty());
            ModContainer java = l.getModContainer("java").get();
            MixinTestSupport.eq("java version", Runtime.version().feature(), ((net.fabricmc.loader.api.SemanticVersion) java.getMetadata()
                    .getVersion()).getVersionComponent(0));
            ModContainer fl = l.getModContainer("fabricloader").get();
            MixinTestSupport.eq("fabricloader version", "0.19.5", fl.getMetadata().getVersion().getFriendlyString());
            var one = l.getModContainer("sample-one").get();
            boolean depsOk = true;
            for (ModDependency d : one.getMetadata().getDepends()) {
                var target = l.getModContainer(d.getModId());
                depsOk &= target.isPresent() && d.matches(target.get().getMetadata().getVersion());
            }
            MixinTestSupport.check("sample one dependencies satisfied by virtual mods", depsOk);

            var roots = one.getRootPaths();
            MixinTestSupport.eq("jar one root count", 1, roots.size());
            MixinTestSupport.check("find manifest", one.findPath("fabric.mod.json").isPresent());
            MixinTestSupport.check("find with leading slash", one.findPath("/fabric.mod.json").isPresent());
            MixinTestSupport.check("find missing", one.findPath("nope.txt").isEmpty());
            MixinTestSupport.check("find traversal", one.findPath("../one.jar").isEmpty());
            MixinTestSupport.eq("read through path", "hello", Files.readString(one.findPath("data/x/y.txt").get()));
            MixinTestSupport.eq("getPath existing", "hello", Files.readString(one.getPath("data/x/y.txt")));
            MixinTestSupport.check("getPath missing does not exist", !Files.exists(one.getPath("data/missing.txt")));
            MixinTestSupport.eq("getRootPath", roots.get(0), one.getRootPath());
            MixinTestSupport.eq("getRoot", roots.get(0), one.getRoot());
            MixinTestSupport.check("roots cached", one.getRootPaths() == roots);
            MixinTestSupport.check("read only", throwsOf(java.nio.file.ReadOnlyFileSystemException.class,
                    () -> Files.writeString(one.getRootPath().resolve("new.txt"), "x")));
            MixinTestSupport.eq("origin kind", ModOrigin.Kind.PATH, one.getOrigin().getKind());
            MixinTestSupport.eq("origin paths", List.of(jarOne), one.getOrigin().getPaths());
            MixinTestSupport.check("no nesting", one.getContainingMod().isEmpty() && one.getContainedMods().isEmpty());
            MixinTestSupport.eq("jar file system", "jar", roots.get(0).toUri().getScheme());

            var two = l.getModContainer("sample_two").get();
            MixinTestSupport.eq("dir root", dirTwo, two.getRootPaths().get(0));
            MixinTestSupport.check("dir find", two.findPath("fabric.mod.json").isPresent());
            MixinTestSupport.check("dir find traversal", two.findPath("../one.jar").isEmpty());
            MixinTestSupport.eq("dir read", SAMPLE_TWO, Files.readString(two.getPath("fabric.mod.json")));
            FileSystem zip = roots.get(0).getFileSystem();
            MixinTestSupport.check("zip open before close", zip.isOpen());
            l.close();
            MixinTestSupport.check("zip closed after close", !zip.isOpen());
            MixinTestSupport.check("closed loader has no mods", l.getAllMods().isEmpty() && !l.isModLoaded("minecraft"));
            return null;
        });
        MixinTestSupport.run("duplicate ids", () -> {
            String json = "{\"id\":\"dup\",\"version\":\"1\"}";
            MixinTestSupport.check("duplicate rejected", throwsOf(IllegalArgumentException.class,
                    () -> loader(List.of(spec(null, json, null), spec(null, json, null)))));
            MixinTestSupport.check("virtual id clash rejected", throwsOf(IllegalArgumentException.class,
                    () -> loader(List.of(spec(null, "{\"id\":\"minecraft\",\"version\":\"1\"}", null)))));
            return null;
        });
        MixinTestSupport.run("mapping resolver and object share", () -> {
            var l = loader(List.of());
            var r = l.getMappingResolver();
            MixinTestSupport.eq("namespaces", List.of("official"), List.copyOf(r.getNamespaces()));
            MixinTestSupport.eq("runtime namespace", "official", r.getCurrentRuntimeNamespace());
            MixinTestSupport.eq("class", "net.minecraft.world.level.Level", r.mapClassName("official", "net.minecraft.world.level.Level"));
            MixinTestSupport.eq("unmap class", "a.B", r.unmapClassName("official", "a.B"));
            MixinTestSupport.eq("field", "level", r.mapFieldName("official", "a.B", "level", "I"));
            MixinTestSupport.eq("method", "tick", r.mapMethodName("official", "a.B", "tick", "()V"));
            MixinTestSupport.check("unknown namespace", throwsOf(IllegalArgumentException.class, () -> r.mapClassName("intermediary", "x")));

            var s = l.getObjectShare();
            MixinTestSupport.check("get absent", s.get("mod:key") == null);
            MixinTestSupport.check("put returns null first", s.put("mod:key", "a") == null);
            MixinTestSupport.eq("get", "a", s.get("mod:key"));
            MixinTestSupport.eq("put returns old", "a", s.put("mod:key", "b"));
            MixinTestSupport.eq("putIfAbsent existing", "b", s.putIfAbsent("mod:key", "c"));
            MixinTestSupport.eq("still b", "b", s.get("mod:key"));
            MixinTestSupport.eq("remove", "b", s.remove("mod:key"));
            MixinTestSupport.check("putIfAbsent new", s.putIfAbsent("mod:key", "d") == null);
            List<String> seen = new ArrayList<>();
            s.whenAvailable("mod:key", (k, v) -> seen.add(k + "=" + v));
            MixinTestSupport.eq("whenAvailable immediate", List.of("mod:key=d"), seen);
            s.whenAvailable("mod:later", (k, v) -> seen.add(k + "=" + v));
            MixinTestSupport.eq("whenAvailable waits", 1, seen.size());
            s.putIfAbsent("mod:later", "z");
            MixinTestSupport.eq("whenAvailable fires on put", List.of("mod:key=d", "mod:later=z"), seen);
            s.put("mod:later", "again");
            MixinTestSupport.eq("whenAvailable fires once", 2, seen.size());
            MixinTestSupport.check("invalid key", throwsOf(IllegalArgumentException.class, () -> s.put("nocolon", "x")));
            MixinTestSupport.check("null value", throwsOf(NullPointerException.class, () -> s.put("mod:k", null)));
            return null;
        });
        MixinTestSupport.run("entrypoints", () -> {
            Map<String, String> src = new java.util.LinkedHashMap<>();
            src.put("a.B", """
                    package a;
                    public class B implements net.fabricmc.api.ModInitializer {
                        public void onInitialize() { System.setProperty("fabricapi.b", String.valueOf(System.getProperty("fabricapi.b", "") + "B")); }
                    }
                    """);
            src.put("a.C", """
                    package a;
                    public class C {
                        public static void init() { System.setProperty("fabricapi.c", "init"); }
                        public static final Runnable HOOK = () -> System.setProperty("fabricapi.hook", "ran");
                    }
                    """);
            src.put("a.D", """
                    package a;
                    public class D {
                        public final Runnable field = () -> System.setProperty("fabricapi.field", "ran");
                        public void go() { System.setProperty("fabricapi.go", "ran"); }
                    }
                    """);
            src.put("a.Single", """
                    package a;
                    public class Single implements net.fabricmc.api.ModInitializer {
                        public void onInitialize() { System.setProperty("fabricapi.single", "ran"); }
                    }
                    """);
            src.put("a.Boom", """
                    package a;
                    public class Boom implements net.fabricmc.api.ModInitializer {
                        public void onInitialize() { throw new IllegalStateException("boom"); }
                    }
                    """);
            src.put("a.Missing", """
                    package a;
                    public class Missing implements net.fabricmc.api.ModInitializer {
                        public Missing() { new b.Gone(); }
                        public void onInitialize() { }
                    }
                    """);
            src.put("b.Gone", "package b; public class Gone {}");
            Path classes = MixinTestSupport.compile(src);
            Files.delete(classes.resolve("b/Gone.class"));
            var cl = new URLClassLoader(new URL[]{classes.toUri().toURL()}, FabricApiTestLoader.class.getClassLoader());
            String json = """
                    {"id":"ep","version":"1.0","entrypoints":{
                      "main":["a.B"],
                      "client":[{"value":"a.C::init","adapter":"default"}],
                      "runnable":["a.C::HOOK","a.D::go","a.D::field"],
                      "boom":["a.B","a.Boom","a.Single"],
                      "missing":["a.Missing"],
                      "kotlin":[{"value":"a.B","adapter":"kotlin"}],
                      "absent":["a.Nope"],
                      "wrong":["a.D"],
                      "none":[]
                    }}
                    """;
            String json2 = "{\"id\":\"ep2\",\"version\":\"1.0\",\"entrypoints\":{\"main\":\"a.Single\"}}";
            var other = new URLClassLoader(new URL[]{classes.toUri().toURL()}, FabricApiTestLoader.class.getClassLoader());
            var l = loader(List.of(spec(null, json, cl), spec(null, json2, other)));
            var mains = l.getEntrypoints("main", ModInitializer.class);
            MixinTestSupport.eq("main count", 2, mains.size());
            MixinTestSupport.eq("main class loader one", cl, mains.get(0).getClass().getClassLoader());
            MixinTestSupport.eq("main class loader two", other, mains.get(1).getClass().getClassLoader());
            MixinTestSupport.check("instances cached", l.getEntrypoints("main", ModInitializer.class).get(0) == mains.get(0));
            var containers = l.getEntrypointContainers("main", ModInitializer.class);
            MixinTestSupport.eq("provider ids", List.of("ep", "ep2"), containers.stream().map(c -> c.getProvider().getMetadata().getId()).toList());
            MixinTestSupport.eq("definition", "a.B", containers.get(0).getDefinition());
            MixinTestSupport.check("container instance", containers.get(0).getEntrypoint() == mains.get(0));

            l.invokeEntrypoints("main", ModInitializer.class, ModInitializer::onInitialize);
            MixinTestSupport.eq("main ran", "B", System.getProperty("fabricapi.b"));
            MixinTestSupport.eq("single ran", "ran", System.getProperty("fabricapi.single"));
            l.invokeEntrypoints("client", ClientModInitializer.class, ClientModInitializer::onInitializeClient);
            MixinTestSupport.eq("static method entrypoint", "init", System.getProperty("fabricapi.c"));
            l.invokeEntrypoints("runnable", Runnable.class, Runnable::run);
            MixinTestSupport.eq("static field entrypoint", "ran", System.getProperty("fabricapi.hook"));
            MixinTestSupport.eq("instance method entrypoint", "ran", System.getProperty("fabricapi.go"));
            MixinTestSupport.eq("instance field entrypoint", "ran", System.getProperty("fabricapi.field"));
            MixinTestSupport.eq("unknown key", List.of(), l.getEntrypoints("nothing", Runnable.class));
            MixinTestSupport.eq("empty key", List.of(), l.getEntrypoints("none", Runnable.class));

            System.clearProperty("fabricapi.single");
            try {
                l.invokeEntrypoints("boom", ModInitializer.class, ModInitializer::onInitialize);
                MixinTestSupport.check("invoke throws on failure", false);
            } catch (EntrypointException e) {
                MixinTestSupport.check("invoke throws on failure", true);
                MixinTestSupport.check("failure names provider", e.getMessage().contains("ep"));
                MixinTestSupport.check("failure keeps cause", findCause(e, "boom"));
            }
            MixinTestSupport.eq("later entrypoints still ran", "ran", System.getProperty("fabricapi.single"));

            for (String key : List.of("missing", "kotlin", "absent", "wrong")) {
                try {
                    l.getEntrypoints(key, ModInitializer.class);
                    MixinTestSupport.check("entrypoint error " + key, false);
                } catch (EntrypointException e) {
                    MixinTestSupport.check("entrypoint error " + key, e.getKey().equals(key) && e.getMessage().contains("ep"));
                }
            }
            return null;
        });
        MixinTestSupport.run("static lifecycle", () -> {
            VellumLoader.clear();
            MixinTestSupport.check("not installed", !VellumLoader.isInstalled());
            MixinTestSupport.check("getInstance before install fails", throwsOf(IllegalStateException.class, () -> FabricLoader.getInstance()));
            var first = loader(List.of(spec(null, "{\"id\":\"one\",\"version\":\"1\"}", null)));
            VellumLoader.install(first);
            MixinTestSupport.check("getInstance returns installed", FabricLoader.getInstance() == first);
            MixinTestSupport.check("current returns installed", VellumLoader.current() == first);
            MixinTestSupport.check("mod visible", FabricLoader.getInstance().isModLoaded("one"));
            first.setGameInstance("game");
            MixinTestSupport.eq("game instance", "game", FabricLoader.getInstance().getGameInstance());
            first.getObjectShare().put("mod:key", "v");
            var second = loader(List.of(spec(null, "{\"id\":\"two\",\"version\":\"1\"}", null)));
            VellumLoader.install(second);
            MixinTestSupport.check("install replaces", FabricLoader.getInstance() == second);
            MixinTestSupport.check("replaced loader dropped state", first.getAllMods().isEmpty() && first.getGameInstance() == null
                    && first.getObjectShare().get("mod:key") == null);
            MixinTestSupport.check("reinstall same instance keeps state", reinstall(second));
            VellumLoader.clear();
            MixinTestSupport.check("cleared", !VellumLoader.isInstalled());
            MixinTestSupport.check("getInstance after clear fails", throwsOf(IllegalStateException.class, () -> FabricLoader.getInstance()));
            MixinTestSupport.check("cleared loader dropped mods", second.getAllMods().isEmpty() && second.mods().isEmpty()
                    && second.mod("two") == null);
            VellumLoader.clear();
            MixinTestSupport.check("clear is idempotent", !VellumLoader.isInstalled());
            MixinTestSupport.check("install null rejected", throwsOf(NullPointerException.class, () -> VellumLoader.install(null)));
            return null;
        });
        MixinTestSupport.run("clear releases mod class loader", () -> {
            WeakReference<ClassLoader> ref = installAndClear();
            boolean collected = false;
            for (int i = 0; i < 40 && !collected; i++) {
                System.gc();
                collected = ref.get() == null;
                if (!collected) {
                    byte[][] pressure = new byte[64][];
                    for (int j = 0; j < pressure.length; j++) {
                        pressure[j] = new byte[1 << 20];
                    }
                }
            }
            MixinTestSupport.check("mod class loader is collectable after clear", collected);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }

    static boolean reinstall(VellumLoader l) {
        VellumLoader.install(l);
        return !l.getAllMods().isEmpty();
    }

    static boolean findCause(Throwable t, String text) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (String.valueOf(c.getMessage()).contains(text)) {
                return true;
            }
            for (Throwable s : c.getSuppressed()) {
                if (findCause(s, text)) {
                    return true;
                }
            }
        }
        return false;
    }
}
