import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.Map;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.vellum.JSONParser;
import net.fabricmc.loader.vellum.ModMetadataImpl;
import net.fabricmc.loader.vellum.VellumLoader;
import net.fabricmc.loader.vellum.VellumMod;

final class ModLoader {
    private ModLoader() {
    }

    static final class ModClassLoader extends URLClassLoader implements vellum.link.ModOwned {
        static {
            ClassLoader.registerAsParallelCapable();
        }

        MixinWeaver.Registry registry;
        ModClassLoader shared;
        java.util.Set<String> sharedPackages;
        java.util.Set<String> only;

        ModClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        String modId;
        boolean shell;
        Path origin;
        Path snapshot;
        long originStamp;
        Map<String, Long> crcs;
        final Map<String, byte[]> overrides = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, java.util.jar.Manifest> manifests = new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public String modId() {
            return modId;
        }

        // Mods that fetch part of themselves at start-up add it to their class path, finding this method by reflection.
        @Override
        public void addURL(URL url) {
            super.addURL(url);
        }

        vellum.link.LinkContext linkContext() {
            for (ClassLoader c = getParent(); c != null; c = c.getParent()) {
                if (c instanceof vellum.link.LinkOwner o) {
                    return o.linkContext();
                }
            }
            return null;
        }

        boolean isLoaded(String name) {
            return findLoadedClass(name) != null;
        }

        byte[] readRaw(String name) throws java.io.IOException {
            byte[] o = overrides.remove(name);
            if (o != null) {
                return o;
            }
            java.net.URL u = findResource(name.replace('.', '/') + ".class");
            if (u == null) {
                return null;
            }
            try (java.io.InputStream in = u.openStream()) {
                return in.readAllBytes();
            }
        }

        byte[] transform(String name, byte[] raw, MixinSpec.MixinInfo info) {
            if (StaticAccessors.applies(info)) {
                return StaticAccessors.rewrite(raw, info);
            }
            if (registry != null && registry.byTarget.containsKey(name.replace('.', '/'))) {
                return JournalHooks.instrument(name, BootLoop.rewrite(MixinWeaver.apply(raw, name, registry, getParent()), this));
            }
            if (info != null && info.model.flags().has(java.lang.reflect.AccessFlag.INTERFACE)
                    && !info.model.flags().has(java.lang.reflect.AccessFlag.PUBLIC)) {
                return AccessWidener.publicInner(raw);
            }
            return JournalHooks.instrument(name, BootLoop.rewrite(raw, this));
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            String dir = name.contains(".") ? name.substring(0, name.lastIndexOf('.')).replace('.', '/') : "";
            if (only != null && !only.contains(dir)) {
                throw new ClassNotFoundException(name);
            }
            if (shared != null && sharedPackages.contains(dir)) {
                return shared.loadClass(name);
            }
            MixinSpec.MixinInfo info = registry == null ? null : registry.byMixin.get(name);
            try {
                boolean overridden = overrides.containsKey(name);
                byte[] raw = readRaw(name);
                if (raw == null) {
                    return super.findClass(name);
                }
                byte[] b = transform(name, raw, info);
                boolean shelled = false;
                if (info == null && (shell || BootLoop.shellSelected(name) || (getParent() instanceof BootLoop.GenLoader g && g.liveTargets.contains(name)))) {
                    vellum.link.LinkContext ctx = linkContext();
                    byte[] sh = ctx == null ? null : ctx.shell(name, b, this);
                    if (sh != null) {
                        b = sh;
                        shelled = true;
                    }
                }
                URL from = overridden ? getURLs()[0] : jarOf(findResource(name.replace('.', '/') + ".class"));
                definePackageOf(name, from);
                // Never signed: a package cannot mix signed classes with the ones rewritten here.
                var src = new java.security.CodeSource(from, (java.security.cert.Certificate[]) null);
                return defineClass(name, b, 0, b.length, new java.security.ProtectionDomain(src, null, this, null));
            } catch (java.io.IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }

        private URL jarOf(URL resource) {
            String s = String.valueOf(resource);
            int end = s.indexOf("!/");
            if (s.startsWith("jar:") && end > 0) {
                try {
                    return java.net.URI.create(s.substring(4, end)).toURL();
                } catch (java.net.MalformedURLException | IllegalArgumentException e) {
                    return getURLs()[0];
                }
            }
            return getURLs()[0];
        }

        private void definePackageOf(String name, URL jar) {
            int dot = name.lastIndexOf('.');
            if (dot < 0 || getDefinedPackage(name.substring(0, dot)) != null) {
                return;
            }
            java.util.jar.Manifest manifest = manifests.computeIfAbsent(jar.toString(), k -> {
                try (JarFile jf = new JarFile(Path.of(jar.toURI()).toFile())) {
                    java.util.jar.Manifest found = jf.getManifest();
                    return found == null ? new java.util.jar.Manifest() : found;
                } catch (java.io.IOException | java.net.URISyntaxException | RuntimeException e) {
                    return new java.util.jar.Manifest();
                }
            });
            try {
                definePackage(name.substring(0, dot), manifest, jar);
            } catch (IllegalArgumentException definedMeanwhile) {
            }
        }

        Class<?> defineGenerated(String name, byte[] bytes) {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                return c != null ? c : defineClass(name, bytes, 0, bytes.length);
            }
        }

        Class<?> findLocal(String name) {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    try {
                        c = findClass(name);
                    } catch (ClassNotFoundException e) {
                        return null;
                    }
                }
                return c;
            }
        }
    }

    static final Map<Path, ModClassLoader> PERSISTENT = new java.util.concurrent.ConcurrentHashMap<>();
    static final Map<String, java.util.Set<String>> NATIVE_PACKAGES = new java.util.concurrent.ConcurrentHashMap<>();

    static ModClassLoader persistent(Path jar, ClassLoader game, java.util.Set<String> packages) throws Exception {
        ModClassLoader l = PERSISTENT.get(jar);
        if (l == null) {
            l = new ModClassLoader(new URL[]{jar.toUri().toURL()}, game.getParent());
            l.only = packages;
            PERSISTENT.put(jar, l);
        }
        return l;
    }

    static final Map<String, List<String>> JAR_CLASSES = new java.util.concurrent.ConcurrentHashMap<>();

    static List<String> classNames(Path jar) {
        return JAR_CLASSES.computeIfAbsent(jar + ":" + jar.toFile().length() + ":" + jar.toFile().lastModified(), k -> {
            List<String> out = new ArrayList<>();
            try (JarFile jf = new JarFile(jar.toFile())) {
                for (var en = jf.entries(); en.hasMoreElements(); ) {
                    String n = en.nextElement().getName();
                    if (n.endsWith(".class") && !n.startsWith("META-INF/")) {
                        out.add(n.substring(0, n.length() - 6).replace('/', '.'));
                    }
                }
            } catch (java.io.IOException e) {
                return List.of();
            }
            return out;
        });
    }

    static java.util.Set<String> nativePackages(Path jar) {
        String key = jar + ":" + jar.toFile().length();
        return NATIVE_PACKAGES.computeIfAbsent(key, k -> scanNativePackages(jar));
    }

    static java.util.Set<String> scanNativePackages(Path jar) {
        Map<String, java.util.Set<String>> refs = new java.util.HashMap<>();
        java.util.Set<String> nativePkgs = new java.util.HashSet<>();
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (var en = jf.entries(); en.hasMoreElements(); ) {
                String n = en.nextElement().getName();
                if (!n.endsWith(".class") || n.startsWith("META-INF/")) {
                    continue;
                }
                String pkg = n.contains("/") ? n.substring(0, n.lastIndexOf('/')) : "";
                java.util.Set<String> out = refs.computeIfAbsent(pkg, p -> new java.util.HashSet<>());
                var m = java.lang.classfile.ClassFile.of().parse(entry(jf, n));
                for (var me : m.methods()) {
                    if (me.flags().has(java.lang.reflect.AccessFlag.NATIVE)) {
                        nativePkgs.add(pkg);
                    }
                }
                for (var e : m.constantPool()) {
                    if (e instanceof java.lang.classfile.constantpool.ClassEntry ce) {
                        String r = ce.asInternalName();
                        while (r.startsWith("[")) {
                            r = r.substring(1);
                        }
                        if (r.startsWith("L") && r.endsWith(";")) {
                            r = r.substring(1, r.length() - 1);
                        }
                        if (r.length() > 1 && !r.startsWith("java/") && !r.startsWith("jdk/") && !r.startsWith("javax/")
                                && !r.startsWith("sun/")) {
                            out.add(r.contains("/") ? r.substring(0, r.lastIndexOf('/')) : "");
                        }
                    }
                }
            }
        } catch (Exception e) {
            return java.util.Set.of();
        }
        java.util.Set<String> result = new java.util.HashSet<>();
        for (String start : nativePkgs) {
            java.util.Set<String> seen = new java.util.HashSet<>();
            java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(java.util.List.of(start));
            boolean ok = true;
            while (!todo.isEmpty() && ok) {
                String p = todo.pop();
                if (!seen.add(p)) {
                    continue;
                }
                java.util.Set<String> r = refs.get(p);
                if (r == null) {
                    ok = false;
                } else {
                    todo.addAll(r);
                }
            }
            if (ok) {
                result.addAll(seen);
            }
        }
        return result;
    }

    static byte[] entry(JarFile jf, String name) throws java.io.IOException {
        var e = jf.getEntry(name);
        if (e == null) {
            return null;
        }
        try (var in = jf.getInputStream(e)) {
            return in.readAllBytes();
        }
    }

    static final String GAME_VERSION = System.getProperty("vellum.gameversion", "26.3");

    @SuppressWarnings("unchecked")
    static List<String> names(Map<String, Object> m, String key) {
        List<String> out = new ArrayList<>();
        if (m.get(key) instanceof List<?> l) {
            for (Object o : l) {
                out.add((String) o);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static void registerConfig(JarFile jf, Path jar, String modId, String config, String env, ClassLoader modLoader,
                               MixinWeaver.Registry registry, PrintStream log) throws Exception {
        byte[] cfg = entry(jf, config);
        if (cfg == null) {
            log.println("  mixin config " + config + " not found in " + jar.getFileName());
            return;
        }
        Map<String, Object> text = JSONParser.parseObject(new String(cfg, StandardCharsets.UTF_8));
        String pkg = (String) text.get("package");
        String prefix = pkg == null ? "" : pkg.replace('.', '/') + "/";
        int priority = text.get("priority") instanceof Number n ? n.intValue() : 1000;
        boolean required = !(text.get("required") instanceof Boolean b) || b;
        int defaultRequire = text.get("injectors") instanceof Map<?, ?> inj && inj.get("defaultRequire") instanceof Number n ? n.intValue() : 0;
        org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin plugin = null;
        if (text.get("plugin") instanceof String pluginName) {
            plugin = (org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin)
                    Class.forName(pluginName, true, modLoader).getDeclaredConstructor().newInstance();
            plugin.onLoad(pkg == null ? "" : pkg);
        }
        List<String> names = new ArrayList<>(names(text, "mixins"));
        names.addAll(names(text, env));
        if (plugin != null) {
            List<String> extra = plugin.getMixins();
            if (extra != null) {
                names.addAll(extra);
            }
        }
        for (String n : names) {
            byte[] bytes = entry(jf, prefix + n.replace('.', '/') + ".class");
            if (bytes == null) {
                log.println("  mixin class " + n + " not found in " + jar.getFileName());
                continue;
            }
            String mixinName = pkg == null ? n : pkg + "." + n;
            if (!org.spongepowered.asm.mixin.transformer.Config.claimMixin(mixinName)) {
                log.println("  mixin: " + mixinName + " skipped, already claimed by another config");
                continue;
            }
            MixinWeaver.register(registry, modId, bytes, priority, required, defaultRequire, plugin, mixinName, log);
            for (List<MixinSpec.MixinInfo> infos : registry.byTarget.values()) {
                for (MixinSpec.MixinInfo info : infos) {
                    if (info.config == null && mixinName.equals(info.name)) {
                        info.config = new org.spongepowered.asm.mixin.transformer.ConfigData(config,
                                org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment(), null, pkg == null ? "" : pkg,
                                priority, required, plugin, new java.util.HashSet<>());
                    }
                }
            }
        }
    }

    static boolean appliesTo(ModEnvironment e, String env) {
        return e == ModEnvironment.UNIVERSAL || (e == ModEnvironment.CLIENT) == env.equals("client");
    }

    record Cand(Path jar, String json, ModMetadataImpl meta, String label, String parent) {
    }

    static void collect(Path jar, List<Cand> out, Path nested, int depth, PrintStream log) {
        collect(jar, jar.getFileName().toString(), null, out, nested, depth, log);
    }

    static void collect(Path jar, String label, String parent, List<Cand> out, Path nested, int depth, PrintStream log) {
        try (JarFile jf = new JarFile(jar.toFile())) {
            byte[] manifest = entry(jf, "fabric.mod.json");
            if (manifest == null) {
                return;
            }
            String json = new String(manifest, StandardCharsets.UTF_8);
            ModMetadataImpl meta = ModMetadataImpl.parse(json);
            out.add(new Cand(jar, json, meta, label, parent));
            if (depth > 3) {
                return;
            }
            for (String inner : meta.jars()) {
                byte[] bytes = entry(jf, inner);
                if (bytes == null) {
                    log.println("  nested jar " + inner + " missing in " + jar.getFileName());
                    continue;
                }
                Path target = nested.resolve(meta.getId() + "_" + Path.of(inner).getFileName());
                if (!Files.exists(target) || Files.size(target) != bytes.length) {
                    Files.createDirectories(nested);
                    Files.write(target, bytes);
                }
                collect(target, label + "!/" + inner, meta.getId(), out, nested, depth + 1, log);
            }
        } catch (Exception e) {
            log.println("  mod " + jar.getFileName() + " unreadable: " + e);
        }
    }

    static String javaVersion() {
        StringBuilder sb = new StringBuilder();
        for (int part : Runtime.version().version()) {
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(part);
        }
        return sb.toString();
    }

    // Fabric Loader ships MixinExtras, so mods depend on it as a mod; Vellum has its own under the same package.
    static final String MIXIN_EXTRAS_VERSION = "0.5.5";

    static List<vellum.deps.ModNode> builtins() {
        return List.of(vellum.deps.ModNode.builtin("minecraft", GAME_VERSION),
                vellum.deps.ModNode.builtin("java", javaVersion()),
                vellum.deps.ModNode.builtin("fabricloader", VellumLoader.LOADER_VERSION).lenient(),
                vellum.deps.ModNode.builtin("mixinextras", MIXIN_EXTRAS_VERSION).lenient());
    }

    // Vellum has its own mod list and provides Mod Menu's API, so mods that ask for it are still satisfied.
    static final String MOD_MENU = "modmenu";

    /** Returns why the mods a reload would load cannot be loaded, or null if they can. Nothing in use is touched. */
    static String problems(Path profile) {
        if (Boolean.getBoolean("vellum.tolerant")) {
            return null;
        }
        List<Path> extras = profile == null ? extraDirs : List.of(profile.resolve("mods"));
        PrintStream quiet = new PrintStream(java.io.OutputStream.nullOutputStream());
        Path unpacked = null;
        try {
            unpacked = Files.createTempDirectory("vellum-check");
            List<Cand> all = new ArrayList<>();
            for (Path jar : jars(Path.of(System.getProperty("vellum.mods", "mods")), extras, quiet)) {
                collect(jar, all, unpacked, 0, quiet);
            }
            resolve(all, "client", quiet);
            return null;
        } catch (IllegalStateException e) {
            return e.getMessage();
        } catch (java.io.IOException e) {
            return "The mods could not be read: " + e.getMessage();
        } finally {
            if (unpacked != null) {
                try (var s = Files.walk(unpacked)) {
                    s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                } catch (java.io.IOException ignored) {
                }
            }
        }
    }

    static List<Path> jars(Path dir, List<Path> extras, PrintStream log) throws java.io.IOException {
        List<Path> found = new ArrayList<>();
        List<Path> dirs = new ArrayList<>();
        dirs.add(dir);
        dirs.addAll(extras);
        for (Path d : dirs) {
            if (Files.isDirectory(d)) {
                try (var s = Files.list(d)) {
                    found.addAll(s.filter(p -> p.toString().endsWith(".jar")).sorted().toList());
                }
            }
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<Path> out = new ArrayList<>();
        for (Path jar : found) {
            if (seen.add(jar.getFileName() + ":" + jar.toFile().length())) {
                out.add(jar);
            } else {
                log.println("  jar " + jar + " ignored, an identical file was already found");
            }
        }
        return out;
    }

    static List<Cand> resolve(List<Cand> all, String env, PrintStream log) {
        List<vellum.deps.ModNode> nodes = new ArrayList<>();
        Map<vellum.deps.ModNode, Cand> byNode = new java.util.IdentityHashMap<>();
        List<vellum.deps.ModNode> provided = new ArrayList<>(builtins());
        for (Cand c : all) {
            if (c.meta().getId().equals(MOD_MENU)) {
                if (provided.stream().noneMatch(n -> n.id.equals(MOD_MENU))) {
                    log.println("  Mod Menu is not loaded, Vellum's mod list replaces it");
                    provided.add(vellum.deps.ModNode.builtin(MOD_MENU, c.meta().getVersion().getFriendlyString()).lenient());
                }
                continue;
            }
            vellum.deps.ModNode n = vellum.deps.ModNode.from(c.meta(), c.label(), c.parent());
            nodes.add(n);
            byNode.put(n, c);
        }
        vellum.deps.Resolution r = vellum.deps.Resolver.resolve(nodes, env, provided);
        for (vellum.deps.ModNode n : r.skipped()) {
            log.println("  mod " + n.id + " skipped for " + env);
        }
        for (vellum.deps.ModNode n : r.dropped()) {
            if (n.nested()) {
                log.println("  mod " + n.id + " duplicate in " + n.label + " ignored");
            }
        }
        if (!r.warnings().isEmpty()) {
            log.println(r.warningText());
        }
        if (!r.ok()) {
            log.println(r.message());
            if (!Boolean.getBoolean("vellum.tolerant")) {
                throw new IllegalStateException(r.message());
            }
            log.println("  tolerant mode, continuing without " + r.dropped().size() + " mods");
        }
        List<Cand> out = new ArrayList<>();
        for (vellum.deps.ModNode n : r.order()) {
            out.add(byNode.get(n));
        }
        return out;
    }

    static void load(Path dir, ClassLoader game, List<String> kinds, List<URLClassLoader> loaders, PrintStream log) throws Exception {
        load(dir, game, kinds, loaders, log, true);
    }

    static MixinWeaver.Registry load(Path dir, ClassLoader game, List<String> kinds, List<URLClassLoader> loaders, PrintStream log,
                                     boolean entrypoints) throws Exception {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        long tStart = System.nanoTime();
        vellum.hooks.ReloadState.set(0.15f, "Loading mods");
        org.spongepowered.asm.service.MixinService.reset();
        MixinWeaver.Registry registry = new MixinWeaver.Registry();
        registry.widening.loader = game;
        if (game instanceof BootLoop.GenLoader gl) {
            gl.mixins = registry;
        }
        String env = kinds.contains("client") ? "client" : "server";
        Path gameDir = Path.of("").toAbsolutePath();
        List<Cand> all = new ArrayList<>();
        for (Path jar : jars(dir, extraDirs, log)) {
            collect(jar, all, gameDir.resolve(".vellum/jars"), 0, log);
        }
        long tCollect = System.nanoTime();
        List<Cand> chosen = resolve(all, env, log);
        if (game instanceof BootLoop.GenLoader gl) {
            StringBuilder fp = new StringBuilder(env).append(Boolean.getBoolean("vellum.tolerant"));
            for (Cand c : chosen) {
                fp.append(';').append(c.jar()).append(':').append(c.jar().toFile().length()).append(':')
                        .append(c.jar().toFile().lastModified());
            }
            gl.fingerprint = Integer.toHexString(fp.toString().hashCode()) + ":" + fp.length();
        }
        java.util.Map<String, ModClassLoader> owners = new java.util.concurrent.ConcurrentHashMap<>();
        if (game instanceof BootLoop.GenLoader gl) {
            gl.owners = owners;
        }
        List<VellumLoader.ModSpec> specs = new ArrayList<>();
        for (Cand c : chosen) {
            boolean live = LiveMods.selected(c.meta().getId());
            Path loadFrom = live ? LiveMods.snapshot(c.jar(), gameDir) : c.jar();
            ModClassLoader modLoader = new ModClassLoader(new URL[]{loadFrom.toUri().toURL()}, game);
            loaders.add(modLoader);
            modLoader.registry = registry;
            modLoader.modId = c.meta().getId();
            if (live) {
                modLoader.shell = true;
                modLoader.origin = c.jar();
                modLoader.snapshot = loadFrom;
                modLoader.crcs = LiveMods.crcs(loadFrom);
                modLoader.originStamp = LiveMods.stamp(c.jar());
                LiveMods.register(modLoader, gameDir);
            }
            java.util.Set<String> shared = nativePackages(c.jar());
            if (!shared.isEmpty()) {
                modLoader.shared = persistent(c.jar(), game, shared);
                modLoader.sharedPackages = shared;
            }
            if (game instanceof BootLoop.GenLoader gl) {
                gl.mods.add(modLoader);
                for (String cn : classNames(c.jar())) {
                    owners.putIfAbsent(cn, modLoader);
                }
            }
            specs.add(new VellumLoader.ModSpec(live ? loadFrom : c.jar(), c.json(), modLoader));
        }
        VellumLoader loader = new VellumLoader(env.equals("client") ? EnvType.CLIENT : EnvType.SERVER, gameDir, gameDir.resolve("config"),
                GAME_VERSION, specs);
        VellumLoader.install(loader);
        long tLoaders = System.nanoTime();
        AccessWidener widener = new AccessWidener();
        for (VellumMod mod : loader.mods()) {
            String awPath = mod.jarPath() == null ? null : mod.metadataImpl().accessWidener();
            if (awPath != null) {
                try (JarFile jf = new JarFile(mod.jarPath().toFile())) {
                    byte[] aw = entry(jf, awPath);
                    if (aw != null) {
                        widener.parse(new String(aw, StandardCharsets.UTF_8));
                    }
                } catch (Exception e) {
                    log.println("  access widener " + awPath + " of " + mod.getMetadata().getId() + " unreadable: " + e);
                }
            }
        }
        if (game instanceof BootLoop.GenLoader gl && !widener.isEmpty()) {
            gl.widener = widener;
        }
        long tWidener = System.nanoTime();
        List<String> failed = new ArrayList<>();
        for (VellumMod mod : loader.mods()) {
            if (mod.jarPath() == null) {
                continue;
            }
            String id = mod.getMetadata().getId();
            try (JarFile jf = new JarFile(mod.jarPath().toFile())) {
                for (var c : mod.metadataImpl().mixinConfigs()) {
                    if (appliesTo(c.environment(), env)) {
                        registerConfig(jf, mod.jarPath(), id, c.config(), env, mod.classLoader(), registry, log);
                    }
                }
            } catch (Throwable t) {
                failed.add(id);
                log.println("  MOD FAILED " + id + " (mixin config): " + root(t));
            }
        }
        if (game instanceof BootLoop.GenLoader gl) {
            java.util.Set<String> targets = new java.util.HashSet<>();
            for (var info : registry.byMixin.values()) {
                if (LiveMods.selected(info.modId)) {
                    for (String t : info.targets) {
                        targets.add(t.replace('/', '.'));
                    }
                }
            }
            gl.liveTargets = targets;
        }
        long tConfigs = System.nanoTime();
        log.println("  mod load ms: collect " + (tCollect - tStart) / 1_000_000 + ", loaders " + (tLoaders - tCollect) / 1_000_000
                + ", widener " + (tWidener - tLoaders) / 1_000_000 + ", configs " + (tConfigs - tWidener) / 1_000_000);
        if (entrypoints) {
            runEntrypoints(loader, "preLaunch", net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint.class,
                    net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint::onPreLaunch, failed, log);
            if (env.equals("client")) {
                pending = () -> {
                    runEntrypoints(loader, "main", net.fabricmc.api.ModInitializer.class, net.fabricmc.api.ModInitializer::onInitialize, failed, log);
                    runEntrypoints(loader, "client", net.fabricmc.api.ClientModInitializer.class,
                            net.fabricmc.api.ClientModInitializer::onInitializeClient, failed, log);
                };
            } else {
                bootstrapGame(game, log);
                runEntrypoints(loader, "main", net.fabricmc.api.ModInitializer.class, net.fabricmc.api.ModInitializer::onInitialize, failed, log);
                runEntrypoints(loader, "server", net.fabricmc.api.DedicatedServerModInitializer.class,
                        net.fabricmc.api.DedicatedServerModInitializer::onInitializeServer, failed, log);
            }
        }
        vellum.hooks.ReloadState.set(0.3f, "Starting Minecraft");
        log.println("  mods loaded: " + loader.getAllMods().size() + ", failed: " + failed.size() + " " + failed);
        return registry;
    }

    static volatile List<Path> extraDirs = List.of();
    static volatile Runnable pending;

    static void runPending() {
        Runnable r = pending;
        pending = null;
        if (r != null) {
            r.run();
        }
    }

    // Client entrypoints run once the user is known, and just before the thread lookup where Fabric API locks the registries
    // and before the options are read.
    static byte[] hookClientInit(byte[] bytes) {
        java.lang.classfile.ClassFile cf = java.lang.classfile.ClassFile.of();
        return cf.transformClass(cf.parse(bytes), java.lang.classfile.ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("<init>"), (cb, ce) -> {
                    if (ce instanceof java.lang.classfile.instruction.InvokeInstruction i && i.name().equalsString("currentThread")
                            && i.owner().asInternalName().equals("java/lang/Thread")) {
                        cb.invokestatic(java.lang.constant.ClassDesc.of("BootLoop"), "clientInit",
                                java.lang.constant.MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_void));
                    }
                    cb.with(ce);
                }));
    }

    static void bootstrapGame(ClassLoader game, PrintStream log) {
        try {
            Class.forName("net.minecraft.SharedConstants", true, game).getMethod("tryDetectVersion").invoke(null);
            Class.forName("net.minecraft.server.Bootstrap", true, game).getMethod("bootStrap").invoke(null);
        } catch (Throwable t) {
            log.println("  game bootstrap before entrypoints failed: " + root(t));
            t.printStackTrace(log);
        }
    }

    static String root(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.toString();
    }

    static <T> void runEntrypoints(VellumLoader loader, String key, Class<T> type, java.util.function.Consumer<? super T> call,
                                   List<String> failed, PrintStream log) {
        try {
            loader.invokeEntrypoints(key, type, call);
        } catch (Throwable t) {
            log.println("  ENTRYPOINT FAILED " + key + ": " + t.getMessage() + " / " + root(t));
            t.printStackTrace(log);
        }
    }

    static void closeAll(List<URLClassLoader> loaders) {
        LiveMods.clear();
        VellumLoader.clear();
        pending = null;
        org.spongepowered.asm.service.MixinService.reset();
        for (URLClassLoader l : loaders) {
            try {
                l.close();
            } catch (Exception ignored) {
            }
        }
        loaders.clear();
    }
}
