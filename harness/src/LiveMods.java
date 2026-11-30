import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class LiveMods {
    private LiveMods() {
    }

    static final String LIVE = System.getProperty("vellum.live", "");
    static final List<ModLoader.ModClassLoader> ENTRIES = new CopyOnWriteArrayList<>();
    static volatile Thread watcher;
    static volatile Path gameDir;
    static volatile String last = "";
    static volatile Runnable resourceReloader;

    static boolean selected(String modId) {
        if (LIVE.isEmpty()) {
            return false;
        }
        if (LIVE.equals("*")) {
            return true;
        }
        for (String s : LIVE.split(",")) {
            if (s.equals(modId)) {
                return true;
            }
        }
        return false;
    }

    static long stamp(Path jar) {
        try {
            return Files.size(jar) * 31 + Files.getLastModifiedTime(jar).toMillis();
        } catch (IOException e) {
            return -1;
        }
    }

    static Path snapshot(Path jar, Path gameDir) throws IOException {
        Path dir = gameDir.resolve(".vellum/live");
        Files.createDirectories(dir);
        Path out = dir.resolve(Long.toHexString(stamp(jar)) + "-" + jar.getFileName());
        if (!Files.exists(out)) {
            Path tmp = dir.resolve("tmp-" + System.nanoTime() + ".jar");
            Files.copy(jar, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        }
        return out;
    }

    static Map<String, Long> crcs(Path jar) {
        Map<String, Long> out = new HashMap<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (var en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                if (!e.isDirectory()) {
                    out.put(e.getName(), e.getCrc());
                }
            }
        } catch (IOException e) {
            BootLoop.ERR.println("  live: cannot read " + jar + ": " + e);
        }
        return out;
    }

    static void register(ModLoader.ModClassLoader l, Path dir) {
        gameDir = dir;
        ENTRIES.add(l);
        ensureWatcher();
    }

    static void clear() {
        ENTRIES.clear();
        resourceReloader = null;
    }

    static synchronized void ensureWatcher() {
        if (watcher != null && watcher.isAlive()) {
            return;
        }
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) {
            root = root.getParent();
        }
        Thread t = new Thread(root, LiveMods::poll, "vellum-live");
        t.setDaemon(true);
        t.setContextClassLoader(LiveMods.class.getClassLoader());
        watcher = t;
        t.start();
    }

    static void poll() {
        Map<ModLoader.ModClassLoader, Long> pendingStamp = new java.util.WeakHashMap<>();
        while (true) {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                return;
            }
            for (ModLoader.ModClassLoader l : ENTRIES) {
                long now = stamp(l.origin);
                if (now == l.originStamp || now < 0) {
                    pendingStamp.remove(l);
                    continue;
                }
                Long seen = pendingStamp.get(l);
                if (seen == null || seen != now) {
                    pendingStamp.put(l, now);
                    continue;
                }
                pendingStamp.remove(l);
                l.originStamp = now;
                try {
                    reload(l);
                } catch (Throwable t) {
                    BootLoop.ERR.println("  live: " + l.modId + " failed: " + t);
                    t.printStackTrace(BootLoop.ERR);
                }
            }
        }
    }

    static String reload(ModLoader.ModClassLoader l) throws IOException {
        long t0 = System.nanoTime();
        Path snap = snapshot(l.origin, gameDir);
        Map<String, Long> now = crcs(snap);
        Map<String, Long> old = l.crcs;
        List<String> reasons = new ArrayList<>();
        Map<String, byte[]> swap = new LinkedHashMap<>();
        Map<String, byte[]> queue = new LinkedHashMap<>();
        List<String> resources = new ArrayList<>();
        Map<String, byte[]> mixinUpdates = new LinkedHashMap<>();
        List<MixinWeaver.Staged> staged = new ArrayList<>();
        BootLoop.GenLoader genLoader = l.getParent() instanceof BootLoop.GenLoader g ? g : null;
        vellum.link.LinkContext ctx = l.linkContext();
        try (ZipFile z = new ZipFile(snap.toFile())) {
            for (var e : now.entrySet()) {
                String entry = e.getKey();
                if (e.getValue().equals(old.get(entry))) {
                    continue;
                }
                if (!entry.endsWith(".class")) {
                    if (entry.equals("fabric.mod.json") || entry.contains("mixins") || entry.endsWith(".accesswidener")) {
                        reasons.add("config changed: " + entry);
                    } else if (entry.startsWith("assets/") || entry.startsWith("data/")) {
                        resources.add(entry);
                    }
                    continue;
                }
                String name = entry.substring(0, entry.length() - 6).replace('/', '.');
                byte[] raw = z.getInputStream(z.getEntry(entry)).readAllBytes();
                if (l.registry != null && l.registry.byMixin.containsKey(name)) {
                    mixinUpdates.put(name, raw);
                } else if (ctx != null && ctx.linkedClass(name)) {
                    byte[] b = l.transform(name, raw, null);
                    var res = ctx.check(name, b);
                    if (res.ok()) {
                        swap.put(name, b);
                    } else {
                        reasons.add(name + ": " + res.problem());
                    }
                } else if (l.isLoaded(name)) {
                    reasons.add("loaded but not swappable: " + name);
                } else {
                    queue.put(name, raw);
                }
            }
        }
        if (!mixinUpdates.isEmpty() && reasons.isEmpty()) {
            if (genLoader == null || ctx == null) {
                reasons.add("mixin update without a generation loader");
            } else {
                for (var e : mixinUpdates.entrySet()) {
                    StringBuilder problem = new StringBuilder();
                    var st = MixinWeaver.stage(l.registry, l.registry.byMixin.get(e.getKey()), e.getValue(), genLoader, problem);
                    if (st == null) {
                        reasons.add(e.getKey() + ": " + problem);
                    } else {
                        staged.add(st);
                    }
                }
                if (reasons.isEmpty()) {
                    for (var st : staged) {
                        MixinWeaver.install(l.registry, st);
                    }
                    java.util.Set<String> targets = new java.util.LinkedHashSet<>();
                    for (var st : staged) {
                        for (String t : st.old().targets) {
                            targets.add(t.replace('/', '.'));
                        }
                    }
                    for (String t : targets) {
                        ClassLoader tl = ctx.loaderOf(t);
                        if (tl == null) {
                            if (genLoader.loaded(t) != null) {
                                reasons.add(t + ": loaded but not shelled");
                            }
                            continue;
                        }
                        byte[] rawTarget;
                        try (java.io.InputStream in = tl.getResourceAsStream(t.replace('.', '/') + ".class")) {
                            rawTarget = in == null ? null : in.readAllBytes();
                        }
                        if (rawTarget == null) {
                            reasons.add(t + ": original bytes not found");
                            continue;
                        }
                        byte[] b = tl instanceof BootLoop.GenLoader g ? g.process(t, rawTarget) : ((ModLoader.ModClassLoader) tl).transform(t, rawTarget, null);
                        var res = ctx.check(t, b);
                        if (res.ok()) {
                            swap.put(t, b);
                        } else {
                            reasons.add(t + ": " + res.problem());
                        }
                    }
                    if (!reasons.isEmpty()) {
                        for (var st : staged) {
                            MixinWeaver.revert(l.registry, st);
                        }
                    }
                }
            }
        }
        if (!reasons.isEmpty()) {
            BootLoop.ERR.println("  live: " + l.modId + " needs a reboot: " + reasons);
            l.crcs = now;
            last = "reboot";
            return "reboot";
        }
        int swapped = 0;
        int methods = 0;
        for (var e : swap.entrySet()) {
            var r = ctx.swap(e.getKey(), e.getValue());
            if (!r.ok()) {
                BootLoop.ERR.println("  live: " + l.modId + " swap of " + e.getKey() + " refused after check: " + r.problem());
            } else {
                swapped++;
                methods += r.swapped().size();
            }
        }
        l.overrides.putAll(queue);
        l.crcs = now;
        l.snapshot = snap;
        if (!staged.isEmpty() && genLoader != null) {
            genLoader.fingerprint = genLoader.fingerprint + "+" + System.nanoTime();
        }
        String reload = "";
        if (!resources.isEmpty()) {
            net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(l.modId)
                    .ifPresent(c -> ((net.fabricmc.loader.vellum.VellumMod) c).repoint(snap));
            Runnable r = resourceReloader;
            reload = ", " + resources.size() + " resources changed" + (r == null ? " (no reloader)" : ", reloading");
            if (r != null) {
                r.run();
            }
        }
        BootLoop.ERR.println("  live: " + l.modId + " updated, " + swapped + " classes swapped (" + methods + " methods), "
                + staged.size() + " mixins re-woven, " + queue.size() + " queued for first load" + reload
                + (ctx == null ? "" : " [journal: " + ctx.journal.describe(l.modId) + "]") + ", " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        last = "ok";
        return "ok";
    }
}
