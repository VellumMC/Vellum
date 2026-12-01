import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public class ClientLoop {
    static List<URL> classpath(Path gameJar, List<Path> libraries, boolean base) throws IOException {
        List<URL> urls = new ArrayList<>();
        if (!base) {
            urls.add(gameJar.toUri().toURL());
        }
        for (Path p : libraries) {
            if (base ? BootLoop.isBase(p) || BootLoop.isSlf4j(p) : !BootLoop.isBase(p)) {
                urls.add(p.toUri().toURL());
            }
        }
        return urls;
    }

    static List<Path> libraryJars(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root.resolve("libraries"))) {
            return s.filter(x -> x.toString().endsWith(".jar")).sorted().toList();
        }
    }

    static List<URL> withHooks(List<URL> urls, String dir) throws IOException {
        Path code = Path.of(ClientLoop.class.getProtectionDomain().getCodeSource().getLocation().getPath());
        if (Files.isRegularFile(code)) {
            List<URL> all = new ArrayList<>(urls);
            all.add(0, new URL("jar:" + code.toUri() + "!/vellum-hooks/" + (dir.equals("gamehooks") ? "game" : "base") + "/"));
            return all;
        }
        Path out = code.resolveSibling(dir).resolve("out");
        if (Files.isDirectory(out)) {
            List<URL> all = new ArrayList<>(urls);
            all.add(0, out.toUri().toURL());
            return all;
        }
        return urls;
    }

    static Object minecraft(BootLoop.GenLoader loader) {
        try {
            Class<?> m = loader.loaded("net.minecraft.client.Minecraft");
            return m == null ? null : m.getMethod("getInstance").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    static Object field(Object o, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static ClientSession.State session;
    static volatile Throwable bootFailure;

    static String screenName(Object mc) {
        try {
            Object gui = mc.getClass().getField("gui").get(mc);
            Object s = gui.getClass().getMethod("screen").invoke(gui);
            Object o = gui.getClass().getMethod("overlay").invoke(gui);
            return "screen=" + (s == null ? "none" : s.getClass().getSimpleName()) + " overlay=" + (o == null ? "none" : o.getClass().getSimpleName());
        } catch (Throwable t) {
            return "? " + t;
        }
    }

    static boolean settled(Object mc, String mode) {
        try {
            Object gui = mc.getClass().getField("gui").get(mc);
            Object s = gui.getClass().getMethod("screen").invoke(gui);
            Object o = gui.getClass().getMethod("overlay").invoke(gui);
            return o == null && (mode.equals("menu") ? s != null : s == null);
        } catch (Throwable t) {
            return true;
        }
    }

    static boolean inGame(Object mc) {
        try {
            return mc.getClass().getField("level").get(mc) != null && mc.getClass().getField("player").get(mc) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean openWorld(Object mc, String level) {
        try {
            Runnable r = () -> {
                try {
                    Object flows = mc.getClass().getMethod("createWorldOpenFlows").invoke(mc);
                    flows.getClass().getMethod("openWorld", String.class, Runnable.class).invoke(flows, level, (Runnable) () -> {
                    });
                } catch (Throwable t) {
                    BootLoop.ERR.println("  could not open world " + level + ": " + t);
                }
            };
            mc.getClass().getMethod("execute", Runnable.class).invoke(mc, r);
            return true;
        } catch (Throwable t) {
            BootLoop.ERR.println("  could not schedule world open: " + t);
            return false;
        }
    }

    static boolean menuUp(Object mc) {
        try {
            return mc != null && (boolean) mc.getClass().getMethod("isGameLoadFinished").invoke(mc);
        } catch (Throwable t) {
            return false;
        }
    }

    static final String[][] GUARDED = {};

    static List<Object[]> snapshotStatics(ClassLoader base) {
        List<Object[]> out = new ArrayList<>();
        for (String[] g : GUARDED) {
            try {
                Field f = Class.forName(g[0], true, base).getDeclaredField(g[1]);
                f.setAccessible(true);
                out.add(new Object[]{f, f.get(null)});
            } catch (Throwable t) {
                BootLoop.ERR.println("  cannot guard " + g[0] + "." + g[1] + ": " + t);
            }
        }
        return out;
    }

    static void restoreStatics(List<Object[]> snap) {
        for (Object[] s : snap) {
            try {
                ((Field) s[0]).set(null, s[1]);
            } catch (Throwable t) {
                BootLoop.ERR.println("  cannot restore " + s[0] + ": " + t);
            }
        }
    }

    static void shutDownCaptured(ThreadGroup group) {
        try {
            Field holderField = Thread.class.getDeclaredField("holder");
            holderField.setAccessible(true);
            Thread[] ts = new Thread[group.activeCount() + 8];
            int n = group.enumerate(ts);
            for (int k = 0; k < n; k++) {
                Object h = holderField.get(ts[k]);
                Field taskField = h.getClass().getDeclaredField("task");
                taskField.setAccessible(true);
                Object task = taskField.get(h);
                if (task == null) {
                    continue;
                }
                for (Field f : task.getClass().getDeclaredFields()) {
                    if (!f.trySetAccessible()) {
                        continue;
                    }
                    Object v = f.get(task);
                    if (v == null) {
                        continue;
                    }
                    try {
                        v.getClass().getMethod("shutDown").invoke(v);
                        BootLoop.ERR.println("  shutDown() on " + v.getClass().getName() + " for thread " + ts[k].getName());
                    } catch (NoSuchMethodException ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            BootLoop.ERR.println("  captured shutDown failed: " + t);
        }
    }

    static void sweepLive(ClassLoader loader) {
        for (var e : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            boolean ctx = t.getContextClassLoader() == loader;
            boolean frames = false;
            for (StackTraceElement f : e.getValue()) {
                String cn = f.getClassName();
                if (cn.startsWith("net.minecraft.") || cn.startsWith("com.mojang.")) {
                    frames = true;
                }
            }
            if (ctx || frames) {
                BootLoop.ERR.println("  live: " + t.getName() + " ctx=" + ctx + " gameFrames=" + frames);
            }
            if (ctx) {
                t.setContextClassLoader(ClientLoop.class.getClassLoader());
            }
            }
    }

    public static void main(String[] args) throws Exception {
        int cycles = Integer.parseInt(args[0]);
        Path root = Path.of(args[1]);
        Path gameDir = Path.of(args[2]);
        Files.createDirectories(gameDir);
        String mode = System.getProperty("vellum.mode", "menu");
        List<String> argList = new ArrayList<>(List.of("--username", "Dev", "--version", "26.3", "--gameDir", gameDir.toString(),
                "--assetsDir", root.resolve("assets").toString(), "--assetIndex", "34", "--accessToken", "0",
                "--uuid", "00000000-0000-0000-0000-000000000000", "--userType", "legacy", "--width", "854", "--height", "480"));
        String[] later = argList.toArray(String[]::new);
        if (mode.equals("server")) {
            argList.addAll(List.of("--quickPlayPath", gameDir.resolve("quickplay.json").toString()));
            argList.addAll(List.of("--quickPlayMultiplayer", "localhost:25599"));
        }
        run(cycles, root.resolve("client.jar"), libraryJars(root), gameDir, argList.toArray(String[]::new), later);
    }

    public static void run(int cycles, Path gameJar, List<Path> libraries, Path gameDir, String[] mcArgsFirst,
            String[] mcArgsLater) throws Exception {
        String mode = System.getProperty("vellum.mode", "menu");
        PrintStream ERR = BootLoop.ERR;
        List<URL> urls = withHooks(classpath(gameJar, libraries, false), "gamehooks");
        URLClassLoader baseLoader = new BootLoop.BaseLoader(withHooks(classpath(gameJar, libraries, true), "basehooks").toArray(URL[]::new), BootLoop.class.getClassLoader());
        BootLoop.baseCl = baseLoader;
        try {
            Class.forName("org.lwjgl.system.APIUtil", true, baseLoader);
        } catch (Throwable t) {
            BootLoop.ERR.println("  could not pre-initialise APIUtil: " + t);
        }
        for (String probe : List.of("io.netty.channel.epoll.Epoll", "io.netty.channel.kqueue.KQueue", "io.netty.channel.uring.IoUring",
                "io.netty.util.concurrent.GlobalEventExecutor", "io.netty.util.concurrent.ImmediateEventExecutor",
                "io.netty.util.concurrent.ImmediateExecutor", "io.netty.util.ThreadDeathWatcher",
                "io.netty.util.internal.PlatformDependent", "io.netty.util.ResourceLeakDetector")) {
            try {
                Class.forName(probe, true, baseLoader);
            } catch (Throwable ignored) {
            }
        }
        javax.imageio.ImageIO.getUseCache();
        ClassLoadingMXBean cl = ManagementFactory.getClassLoadingMXBean();
        ERR.println("cycle,menu_ms,stop_ms,loaded,total_loaded,unloaded,heap_mb,threads_left,loader_freed,exit_code");
        final boolean sessionMode = Boolean.getBoolean("vellum.session");
        vellum.auto.ReloadRequest.checkWith(ModLoader::problems);
        boolean recovering = false;
        boolean revert = false;
        String goodMods = System.getProperty("vellum.mods");
        List<Path> goodExtras = ModLoader.extraDirs;
        String goodActive = vellum.auto.Packs.active();
        ClientSession.State prior = null;
        for (int i = 1; sessionMode || i <= cycles; i++) {
            PrintStream out0 = System.out;
            PrintStream err0 = System.err;
            InputStream in0 = System.in;
            Thread.UncaughtExceptionHandler handler0 = Thread.getDefaultUncaughtExceptionHandler();
            BootLoop.exitCode = Integer.MIN_VALUE;
            bootFailure = null;
            final long genStartMs = System.currentTimeMillis();
            revert = false;
            List<Object[]> statics = snapshotStatics(baseLoader);
            BootLoop.GenLoader loader = new BootLoop.GenLoader(urls.toArray(URL[]::new), ClientLoop.class.getClassLoader(), baseLoader);
            WeakReference<ClassLoader> ref = new WeakReference<>(loader);
            ThreadGroup group = new ThreadGroup("gen" + i);
            final List<URLClassLoader> modLoaders = new ArrayList<>();
            final int gen = i;
            Thread boot = new Thread(group, () -> {
                try {
                    ClassLoader cur = Thread.currentThread().getContextClassLoader();
                    ModLoader.load(Path.of(System.getProperty("vellum.mods", "mods")), cur, List.of("main", "client"), modLoaders, BootLoop.ERR);
                    Class.forName("net.minecraft.client.main.Main", true, cur).getMethod("main", String[].class)
                            .invoke(null, (Object) (gen == 1 ? mcArgsFirst : mcArgsLater));
                } catch (Throwable t) {
                    Throwable c = t.getCause() != null ? t.getCause() : t;
                    if (!(c instanceof BootLoop.ExitSignal)) {
                        c.printStackTrace();
                        bootFailure = c;
                    }
                }
            }, "boot");
            boot.setContextClassLoader(loader);
            long t0 = System.nanoTime();
            HttpCache.generation = i;
            ERR.println("gen " + i + " start " + java.time.LocalTime.now());
            Sampler sampler = Boolean.getBoolean("vellum.sample") ? new Sampler() : null;
            if (sampler != null) {
                sampler.start();
            }
            boot.start();
            Object mc = null;
            boolean up = false;
            boolean joined = false;
            long menuSeen = 0;
            String lastScreen = "";
            while ((System.nanoTime() - t0) / 1_000_000 < 180_000 && boot.isAlive()) {
                Thread.sleep(50);
                if (mc != null && vellum.hooks.ReloadState.active) {
                    String now = screenName(mc);
                    if (!now.equals(lastScreen)) {
                        ERR.println("  screen -> " + now + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)");
                        lastScreen = now;
                    }
                }
                if (mc == null && boot.getName().equals("Render thread")) {
                    Thread.sleep(500);
                    mc = minecraft(loader);
                }
                if (i > 1 && session != null && !joined && menuUp(mc)) {
                    if (menuSeen == 0) {
                        menuSeen = System.nanoTime();
                    } else if ((System.nanoTime() - menuSeen) / 1_000_000 > 2000) {
                        ERR.println("  session restore: " + session.describe());
                        joined = ClientSession.restore(mc, loader, session);
                    }
                } else if (i == 1 && mode.equals("world") && !joined && menuUp(mc)) {
                    if (menuSeen == 0) {
                        menuSeen = System.nanoTime();
                    } else if ((System.nanoTime() - menuSeen) / 1_000_000 > 4000) {
                        joined = openWorld(mc, System.getProperty("vellum.world", "TestWorld"));
                    }
                }
                if (menuUp(mc) && (sessionMode ? (i == 1 || session == null || joined) : (mode.equals("menu") || inGame(mc)))) {
                    up = true;
                    break;
                }
            }
            if (up && vellum.hooks.ReloadState.active) {
                long settle0 = System.nanoTime();
                while (!settled(mc, mode) && (System.nanoTime() - settle0) < 20_000_000_000L) {
                    Thread.sleep(50);
                }
                vellum.hooks.ReloadState.end();
            }
            if (up && sessionMode) {
                if (recovering) {
                    if (goodMods == null) {
                        System.clearProperty("vellum.mods");
                    } else {
                        System.setProperty("vellum.mods", goodMods);
                    }
                    ModLoader.extraDirs = goodExtras;
                    vellum.auto.Packs.restore(goodActive);
                    recovering = false;
                } else {
                    try {
                        GoodMods.commit(Path.of("").toAbsolutePath());
                    } catch (Exception e) {
                        ERR.println("  could not keep the working mods: " + e);
                    }
                    goodMods = System.getProperty("vellum.mods");
                    goodExtras = ModLoader.extraDirs;
                    goodActive = vellum.auto.Packs.active();
                }
                if (vellum.auto.Revert.pending()) {
                    try {
                        Class.forName("vellum.ui.RevertNotice", true, loader).getMethod("open").invoke(null);
                    } catch (Throwable t) {
                        ERR.println("  could not show the reload notice: " + t);
                    }
                }
            }
            if (up && mc != null) {
                final Object mcRef = mc;
                LiveMods.resourceReloader = () -> {
                    try {
                        mcRef.getClass().getMethod("execute", Runnable.class).invoke(mcRef, (Runnable) () -> {
                            try {
                                mcRef.getClass().getMethod("reloadResourcePacks").invoke(mcRef);
                                Object srv = mcRef.getClass().getMethod("getSingleplayerServer").invoke(mcRef);
                                if (srv != null) {
                                    srv.getClass().getMethod("execute", Runnable.class).invoke(srv, (Runnable) () -> {
                                        try {
                                            Object repo = srv.getClass().getMethod("getPackRepository").invoke(srv);
                                            repo.getClass().getMethod("reload").invoke(repo);
                                            Object ids = repo.getClass().getMethod("getSelectedIds").invoke(repo);
                                            srv.getClass().getMethod("reloadResources", java.util.Collection.class).invoke(srv, ids);
                                        } catch (Throwable t) {
                                            BootLoop.ERR.println("  live: server data reload failed: " + t);
                                        }
                                    });
                                }
                            } catch (Throwable t) {
                                BootLoop.ERR.println("  live: reload failed: " + t);
                            }
                        });
                    } catch (Throwable t) {
                        BootLoop.ERR.println("  live: could not schedule reload: " + t);
                    }
                };
                if (System.getProperty("vellum.live.test") != null && i == 1) {
                    Thread.sleep(2000);
                    LiveTest.runClient(mc, loader);
                }
            }
            if (up) {
                ERR.println("  " + loader.link.journal.summary(40).replace("\n", "\n  "));
                ERR.println("  journal owner lookups took " + vellum.link.Journal.WALK_NS.get() / 1_000_000 + " ms");
                try {
                    loader.link.journal.write(gameDir.resolve(".vellum/journal.tsv"));
                } catch (Exception e) {
                    ERR.println("  could not write the journal: " + e);
                }
            }
            long menuMs = (System.nanoTime() - t0) / 1_000_000;
            if (sampler != null) {
                sampler.report(ERR);
            }
            if (!up) {
                ERR.println("cycle " + i + ": main menu never came up (boot alive=" + boot.isAlive() + ")");
                if (!sessionMode || i == 1 || recovering || !GoodMods.available(Path.of("").toAbsolutePath())) {
                    ERR.println("aborting");
                    Runtime.getRuntime().halt(2);
                }
                revert = true;
                String why = CrashReason.of(gameDir.toAbsolutePath(), genStartMs, bootFailure);
                String changes = GoodMods.changes(ModLoader.jars(Path.of(System.getProperty("vellum.mods", "mods")), ModLoader.extraDirs,
                        new PrintStream(java.io.OutputStream.nullOutputStream())));
                vellum.auto.Revert.set("Reloading the mods would have crashed the game with this error:\n\n" + why
                        + (changes.isEmpty() ? "" : "\n\nChanged since the last working mods: " + changes + "."));
                ERR.println("  reverting to the last working mods; the reload would have crashed with:\n" + why);
                System.setProperty("vellum.mods", GoodMods.dir(Path.of("").toAbsolutePath()).toString());
                ModLoader.extraDirs = List.of();
                session = prior;
                recovering = true;
            }
            try {
                for (var w : BootLoop.keptWindows.entrySet()) {
                    long fl = (long) BootLoop.sdl("org.lwjgl.sdl.SDLVideo", "SDL_GetWindowFlags", new Class<?>[]{long.class}, w.getValue());
                    ERR.println("  window created-with=0x" + Long.toHexString(w.getKey()) + " now=0x" + Long.toHexString(fl)
                            + " hidden=" + ((fl & 0x8) != 0) + " occluded=" + ((fl & 0x4) != 0) + " minimized=" + ((fl & 0x40) != 0)
                            + " inputFocus=" + ((fl & 0x200) != 0));
                }
            } catch (Throwable t) {
                ERR.println("  window flags failed: " + t);
            }
            vellum.auto.ReloadRequest request = null;
            boolean ended = false;
            if (revert) {
                ERR.println("  stopping the failed generation");
            } else if (sessionMode) {
                long waitStart = System.nanoTime();
                long maxMs = Long.getLong("vellum.session.max", 0L);
                while (boot.isAlive() && !vellum.auto.ReloadRequest.waiting() && (maxMs == 0 || (System.nanoTime() - waitStart) / 1_000_000 < maxMs)) {
                    Thread.sleep(100);
                }
                request = vellum.auto.ReloadRequest.take();
                ended = request == null;
            } else {
                Thread.sleep(mode.equals("menu") ? 3000 : 10000);
            }
            long t1 = System.nanoTime();
            if (sessionMode ? request != null : i < cycles) {
                vellum.hooks.ReloadState.begin("Stopping game");
                if (request != null && (request.kind().equals("menu") || request.kind().equals("pack"))) {
                    session = null;
                    prior = null;
                    if (request.kind().equals("pack")) {
                        ModLoader.extraDirs = request.profile() == null ? List.of() : List.of(request.profile().resolve("mods"));
                        vellum.auto.Packs.activate(request.profile());
                    }
                    ERR.println("  reload requested from the menu" + (request.kind().equals("pack") ? " with " + (request.profile() == null ? "no pack" : request.profile()) : ""));
                } else if (request != null) {
                    prior = ClientSession.capture(mc);
                    session = new ClientSession.State(request.kind(), request.address(), request.name(), request.type(), null);
                    ModLoader.extraDirs = List.of(request.profile().resolve("mods"));
                    vellum.auto.Packs.activate(request.profile());
                    ERR.println("  reload requested for " + session.describe() + " with the mods in " + request.profile());
                } else {
                    session = ClientSession.capture(mc);
                    prior = session;
                    ERR.println("  session captured: " + (session == null ? "none" : session.describe()));
                }
            }
            if (up) {
                ERR.println("  journal before exit: " + loader.link.journal.summary(14).replace("\n", "\n  "));
                try {
                    loader.link.journal.write(gameDir.resolve(".vellum/journal-exit.tsv"));
                } catch (Exception e) {
                    ERR.println("  could not write the journal: " + e);
                }
            }
            if (boot.isAlive()) {
                if (mc != null) {
                    mc.getClass().getMethod("stop").invoke(mc);
                } else {
                    boot.interrupt();
                }
            }
            boot.join(60_000);
            long stopMs = (System.nanoTime() - t1) / 1_000_000;
            if (boot.isAlive()) {
                ERR.println("cycle " + i + ": client still running after stop, aborting");
                Runtime.getRuntime().halt(2);
            }
            BootLoop.teardown(group, loader);
            vellum.auto.Lifecycle.closeAll();
            if (vellum.hooks.ReloadState.active) {
                vellum.hooks.ReloadState.set(0.12f, "Releasing the old game");
                BootLoop.showReloadScreen();
            }
            shutDownCaptured(group);
            BootLoop.runHooks();
            if (ended) {
                ERR.println("finished");
                System.exit(BootLoop.exitCode == Integer.MIN_VALUE ? 0 : BootLoop.exitCode);
            }
            Thread.sleep(500);
            Thread[] left = new Thread[group.activeCount() + 8];
            int n = group.enumerate(left);
            for (int k = 0; k < n; k++) {
                ERR.println("  left: " + left[k].getName() + " daemon=" + left[k].isDaemon());
                left[k].interrupt();
            }
            ERR.println("  closed " + BootLoop.closeWatchServices(left, n) + " watch services");
            Thread.sleep(1000);
            Thread[] alive = new Thread[group.activeCount() + 8];
            int after = group.enumerate(alive);
            for (int k = 0; k < after; k++) {
                ERR.println("  survived interrupt: " + alive[k].getName());
            }
            int code = BootLoop.exitCode;
            System.setOut(out0);
            System.setErr(err0);
            System.setIn(in0);
            restoreStatics(statics);
            BootLoop.releaseNativeCallbacks();
            BootLoop.releaseExecutors();
            ERR.println("  cleared " + BootLoop.clearThreadLocals(loader) + " thread locals, stopped "
                    + BootLoop.stopTimers(loader) + " timers");
            BootLoop.resetLwjglConfiguration();
            for (int k = 0; k < n; k++) {
                left[k].setContextClassLoader(ClientLoop.class.getClassLoader());
            }
            sweepLive(loader);
            Thread.setDefaultUncaughtExceptionHandler(handler0);
            loader.close();
            ModLoader.closeAll(modLoaders);
            loader = null;
            boot = null;
            mc = null;
            left = null;
            alive = null;
            group = null;
            int gcs = 0;
            for (; gcs < 60 && ref.get() != null; gcs++) {
                System.gc();
                Thread.sleep(250);
            }
            ERR.println("  gc rounds until freed: " + gcs);
            System.gc();
            ERR.println(i + "," + menuMs + "," + stopMs + "," + cl.getLoadedClassCount() + ","
                    + cl.getTotalLoadedClassCount() + "," + cl.getUnloadedClassCount() + "," + BootLoop.usedHeapMb() + ","
                    + n + "/" + after + "," + (ref.get() == null) + "," + (code == Integer.MIN_VALUE ? "none" : code));
            ERR.println("  loader: classes=" + BootLoop.CLS.getAndSet(0) + " cached=" + BootLoop.HITS.getAndSet(0) + " kb=" + BootLoop.BYTES.getAndSet(0) / 1024
                    + " read_ms=" + BootLoop.READ_NS.getAndSet(0) / 1_000_000 + " rewrite_ms=" + BootLoop.REWRITE_NS.getAndSet(0) / 1_000_000
                    + " define_ms=" + BootLoop.DEFINE_NS.getAndSet(0) / 1_000_000);
            if (Integer.getInteger("vellum.dump", -1) == i) {
                Path f = Path.of("gen.hprof");
                Files.deleteIfExists(f);
                ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class).dumpHeap(f.toString(), true);
                ERR.println("heap dumped to " + f.toAbsolutePath());
            }
        }
        ERR.println("finished");
        System.exit(0);
    }
}
