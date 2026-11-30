import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.constant.ConstantDesc;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class LiveTest {
    private LiveTest() {
    }

    static byte[] addEntries(byte[] jar, boolean field, boolean extraClass) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar)); ZipOutputStream zo = new ZipOutputStream(out)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                byte[] data = in.readAllBytes();
                if (field && e.getName().equals("dev/vellum/testmod/Greeter.class")) {
                    ClassFile cf = ClassFile.of();
                    data = cf.transformClass(cf.parse(data), java.lang.classfile.ClassTransform.endHandler(cb -> cb.withField("added", java.lang.constant.ConstantDescs.CD_int,
                            java.lang.classfile.ClassFile.ACC_PUBLIC)));
                }
                zo.putNextEntry(new ZipEntry(e.getName()));
                zo.write(data);
                zo.closeEntry();
            }
            if (extraClass) {
                byte[] extra = ClassFile.of().build(java.lang.constant.ClassDesc.of("dev.vellum.testmod.Extra"), cb -> {
                    cb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                    cb.withMethodBody("hi", java.lang.constant.MethodTypeDesc.of(java.lang.constant.ConstantDescs.CD_String),
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, c -> c.ldc("extra").areturn());
                });
                zo.putNextEntry(new ZipEntry("dev/vellum/testmod/Extra.class"));
                zo.write(extra);
                zo.closeEntry();
            }
        }
        return out.toByteArray();
    }

    static byte[] patch(byte[] jar, String from, String to) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar)); ZipOutputStream zo = new ZipOutputStream(out)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                byte[] data = in.readAllBytes();
                if (e.getName().equals("dev/vellum/testmod/Greeter.class")) {
                    ClassFile cf = ClassFile.of();
                    data = cf.transformClass(cf.parse(data), ClassTransform.transformingMethodBodies((cb, ce) -> {
                        if (ce instanceof ConstantInstruction.LoadConstantInstruction l && l.constantValue() instanceof String s && s.startsWith(from)) {
                            cb.ldc((ConstantDesc) (to + s.substring(from.length())));
                        } else {
                            cb.with(ce);
                        }
                    }));
                }
                zo.putNextEntry(new ZipEntry(e.getName()));
                zo.write(data);
                zo.closeEntry();
            }
        }
        return out.toByteArray();
    }

    static byte[] patchEntry(byte[] jar, String entry, String from, String to) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar)); ZipOutputStream zo = new ZipOutputStream(out)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                byte[] data = in.readAllBytes();
                if (e.getName().equals(entry)) {
                    data = new String(data, java.nio.charset.StandardCharsets.UTF_8).replace(from, to).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                }
                zo.putNextEntry(new ZipEntry(e.getName()));
                zo.write(data);
                zo.closeEntry();
            }
        }
        return out.toByteArray();
    }

    static String readResource(Object manager, ClassLoader loader, String ns, String path) {
        try {
            Class<?> idc = Class.forName("net.minecraft.resources.Identifier", true, loader);
            Class<?> rmc = Class.forName("net.minecraft.server.packs.resources.ResourceManager", true, loader);
            Object id = idc.getMethod("fromNamespaceAndPath", String.class, String.class).invoke(null, ns, path);
            java.util.Optional<?> o = (java.util.Optional<?>) rmc.getMethod("getResource", idc).invoke(manager, id);
            if (o.isEmpty()) {
                return null;
            }
            Object res = o.get();
            Method open = Class.forName("net.minecraft.server.packs.resources.Resource", true, loader).getMethod("open");
            try (java.io.InputStream in = (java.io.InputStream) open.invoke(res)) {
                return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            return "error " + t;
        }
    }

    static String serverData(Object mc, BootLoop.GenLoader loader) {
        try {
            Object srv = mc.getClass().getMethod("getSingleplayerServer").invoke(mc);
            if (srv == null) {
                return "-";
            }
            return readResource(srv.getClass().getMethod("getResourceManager").invoke(srv), loader, "vellum_testmod", "hello.txt");
        } catch (Throwable t) {
            return "error " + t;
        }
    }

    static String both(Object mc, BootLoop.GenLoader loader) throws Exception {
        Method manager = mc.getClass().getMethod("getResourceManager");
        return readResource(manager.invoke(mc), loader, "vellum_testmod", "hello.txt") + " | " + serverData(mc, loader);
    }

    static String await(Object mc, BootLoop.GenLoader loader, String want) throws Exception {
        long end = System.nanoTime() + 30_000_000_000L;
        String now = both(mc, loader);
        while (System.nanoTime() < end && !now.startsWith(want + " |") ) {
            Thread.sleep(100);
            now = both(mc, loader);
        }
        while (System.nanoTime() < end && !serverData(mc, loader).equals("-") && !now.endsWith("| " + want)) {
            Thread.sleep(100);
            now = both(mc, loader);
        }
        return now;
    }

    static void runClient(Object mc, BootLoop.GenLoader loader) {
        try {
            Path mods = Path.of(System.getProperty("vellum.mods", "mods")).resolve("vellum_testmod.jar");
            String before = both(mc, loader);
            byte[] original = Files.readAllBytes(mods);
            long t0 = System.nanoTime();
            replace(mods, patchEntry(patchEntry(original, "assets/vellum_testmod/hello.txt", "v1", "v2"), "data/vellum_testmod/hello.txt", "v1", "v2"));
            String after = await(mc, loader, "hello v2");
            long up = (System.nanoTime() - t0) / 1_000_000;
            t0 = System.nanoTime();
            replace(mods, original);
            String back = await(mc, loader, "hello v1");
            long down = (System.nanoTime() - t0) / 1_000_000;
            String expect = serverData(mc, loader).equals("-") ? "-" : null;
            boolean ok = after.startsWith("hello v2 |") && back.startsWith("hello v1 |") && (expect != null || (after.endsWith("| hello v2") && back.endsWith("| hello v1")));
            BootLoop.ERR.println("  live resource test (client | integrated server): before=[" + before + "] edited=[" + after + "] (" + up
                    + " ms) restored=[" + back + "] (" + down + " ms), " + (ok ? "PASS" : "FAIL"));
        } catch (Throwable t) {
            BootLoop.ERR.println("  live resource test failed: " + t);
            t.printStackTrace(BootLoop.ERR);
        }
    }

    static byte[] patchMixin(byte[] jar, boolean addField, String from, String to) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar)); ZipOutputStream zo = new ZipOutputStream(out)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                byte[] data = in.readAllBytes();
                if (e.getName().equals("dev/vellum/testmod/mixin/SharedConstantsMixin.class")) {
                    ClassFile cf = ClassFile.of();
                    if (addField) {
                        data = cf.transformClass(cf.parse(data), ClassTransform.endHandler(cb -> cb.withField("extraField", java.lang.constant.ConstantDescs.CD_int,
                                ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC)));
                    } else {
                        data = cf.transformClass(cf.parse(data), ClassTransform.transformingMethodBodies((cb, ce) -> {
                            if (ce instanceof ConstantInstruction.LoadConstantInstruction l && from.equals(l.constantValue())) {
                                cb.ldc((ConstantDesc) to);
                            } else {
                                cb.with(ce);
                            }
                        }));
                    }
                }
                zo.putNextEntry(new ZipEntry(e.getName()));
                zo.write(data);
                zo.closeEntry();
            }
        }
        return out.toByteArray();
    }

    static String marker(BootLoop.GenLoader loader, Class<?> sc, Class<?> marker) throws Exception {
        sc.getMethod("getCurrentVersion").invoke(null);
        return (String) marker.getField("last").get(null);
    }

    static void runMixin(BootLoop.GenLoader loader) {
        try {
            Class<?> sc = loader.loaded("net.minecraft.SharedConstants");
            Class<?> marker = null;
            for (ModLoader.ModClassLoader m : loader.mods) {
                if ("vellum_testmod".equals(m.modId)) {
                    marker = m.loadClass("dev.vellum.testmod.Marker");
                }
            }
            if (sc == null || marker == null) {
                BootLoop.ERR.println("  live mixin test: classes not found");
                return;
            }
            Path mods = Path.of("mods/vellum_testmod.jar");
            byte[] original = Files.readAllBytes(mods);
            String before = marker(loader, sc, marker);
            long t0 = System.nanoTime();
            LiveMods.last = "";
            replace(mods, patchMixin(original, false, "m1", "m2"));
            String after = before;
            long end = System.nanoTime() + 15_000_000_000L;
            while (System.nanoTime() < end && !"m2".equals(after)) {
                Thread.sleep(50);
                after = marker(loader, sc, marker);
            }
            long up = (System.nanoTime() - t0) / 1_000_000;
            LiveMods.last = "";
            replace(mods, patchMixin(original, true, null, null));
            end = System.nanoTime() + 10_000_000_000L;
            while (LiveMods.last.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(50);
            }
            boolean refused = LiveMods.last.equals("reboot") && "m2".equals(marker(loader, sc, marker));
            t0 = System.nanoTime();
            LiveMods.last = "";
            replace(mods, original);
            String back = after;
            end = System.nanoTime() + 15_000_000_000L;
            while (System.nanoTime() < end && !"m1".equals(back)) {
                Thread.sleep(50);
                back = marker(loader, sc, marker);
            }
            long down = (System.nanoTime() - t0) / 1_000_000;
            BootLoop.ERR.println("  live mixin test: before=[" + before + "] edited=[" + after + "] (" + up + " ms) structural change "
                    + (refused ? "refused, behaviour kept" : "NOT refused") + " restored=[" + back + "] (" + down + " ms), "
                    + ("m1".equals(before) && "m2".equals(after) && refused && "m1".equals(back) ? "PASS" : "FAIL"));
        } catch (Throwable t) {
            BootLoop.ERR.println("  live mixin test failed: " + t);
            t.printStackTrace(BootLoop.ERR);
        }
    }

    static void replace(Path mods, byte[] bytes) throws Exception {
        Path tmp = mods.resolveSibling("live-test.tmp");
        Files.write(tmp, bytes);
        Files.move(tmp, mods, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static String await(Object inst, Method greet, String prefix) throws Exception {
        long end = System.nanoTime() + 15_000_000_000L;
        String r = "";
        while (System.nanoTime() < end) {
            r = (String) greet.invoke(inst, "x");
            if (r.startsWith(prefix)) {
                return r;
            }
            Thread.sleep(50);
        }
        return r;
    }

    static void run(BootLoop.GenLoader loader) {
        try {
            Class<?> g = null;
            for (ModLoader.ModClassLoader m : loader.mods) {
                if ("vellum_testmod".equals(m.modId)) {
                    g = m.findLocal("dev.vellum.testmod.Greeter");
                }
            }
            if (g == null) {
                BootLoop.ERR.println("  live test: Greeter not found (run with -Dvellum.live=vellum_testmod)");
                return;
            }
            Object inst = g.getField("INSTANCE").get(null);
            Method greet = g.getMethod("greet", String.class);
            Method tag = g.getMethod("tag");
            String before = (String) greet.invoke(inst, "a") + " " + tag.invoke(null);
            Path mods = Path.of("mods/vellum_testmod.jar");
            byte[] original = Files.readAllBytes(mods);
            long t0 = System.nanoTime();
            replace(mods, patch(original, "v1", "v2"));
            String after = await(inst, greet, "v2") + " " + tag.invoke(null);
            long up = (System.nanoTime() - t0) / 1_000_000;
            t0 = System.nanoTime();
            replace(mods, original);
            String back = await(inst, greet, "v1") + " " + tag.invoke(null);
            long down = (System.nanoTime() - t0) / 1_000_000;
            LiveMods.last = "";
            replace(mods, addEntries(original, true, false));
            long end = System.nanoTime() + 10_000_000_000L;
            while (LiveMods.last.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(50);
            }
            String structural = LiveMods.last + " " + greet.invoke(inst, "y");
            boolean refused = LiveMods.last.equals("reboot") && ((String) greet.invoke(inst, "y")).startsWith("v1");
            LiveMods.last = "";
            replace(mods, addEntries(original, false, true));
            end = System.nanoTime() + 10_000_000_000L;
            while (LiveMods.last.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(50);
            }
            Object hi = null;
            for (ModLoader.ModClassLoader m : loader.mods) {
                if ("vellum_testmod".equals(m.modId)) {
                    hi = m.loadClass("dev.vellum.testmod.Extra").getMethod("hi").invoke(null);
                }
            }
            BootLoop.ERR.println("  live test: structural change " + (refused ? "refused (needs reboot), behaviour kept" : "NOT refused: " + structural)
                    + "; new class loaded from the update: " + hi);
            replace(mods, original);
            BootLoop.ERR.println("  live test: before=[" + before + "] edited=[" + after + "] (" + up + " ms) restored=[" + back + "] (" + down
                    + " ms), " + (after.startsWith("v2") && after.endsWith("v2") && back.startsWith("v1") && back.endsWith("v1") ? "PASS" : "FAIL"));
        } catch (Throwable t) {
            BootLoop.ERR.println("  live test failed: " + t);
            t.printStackTrace(BootLoop.ERR);
        }
    }
}
