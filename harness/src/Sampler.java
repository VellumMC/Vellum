import java.util.HashMap;
import java.util.Map;

final class Sampler extends Thread {
    final Map<String, Integer> top = new HashMap<>();
    final Map<String, Integer> owner = new HashMap<>();
    final Map<String, Integer> origin = new HashMap<>();
    final Map<String, Integer> sprite = new HashMap<>();
    final Map<String, Integer> entry = new HashMap<>();
    final Map<String, Integer> patreon = new HashMap<>();
    final Map<String, Integer> byThread = new HashMap<>();
    static final String[][] RULES = {{"MixinWeaver.apply", "weave"}, {"BootLoop.rewrite", "rewrite"}, {"MemberWidening", "widen"},
            {"AccessWidener", "accesswidener"}, {"ClassLoader.defineClass", "define"}, {"ModLoader.registerConfig", "mixincfg"},
            {"ModLoader.runEntrypoints", "entrypoints"}, {"ModLoader.collect", "collect"}, {"ModLoader.nativePackages", "nativescan"},
            {"NativeImage.read", "png-decode"}, {"STBImage", "png-decode"}, {"stbi", "png-decode"}, {"Stitcher", "stitch"},
            {"listResources", "list-resources"}, {"FileToIdConverter", "list-resources"}, {"TextureAtlas.upload", "atlas-upload"},
            {"TextureAtlas.", "atlas-other"}, {"SpriteLoader", "atlas-load"}, {"SpriteSource", "atlas-sources"},
            {"SpriteResourceLoader", "sprite-load"}, {"SpriteContents", "sprite-contents"}, {"GpuDevice", "gpu"}, {"createTexture", "gpu"},
            {"writeToTexture", "gpu"}, {"BlockStateModel", "models"}, {"ModelBakery", "models"}, {"ModelBaker", "models"}, {"Inflater", "inflate"}, {"SimpleReloadInstance", "reload"},
            {"ReloadableResourceManager", "reload"}, {"FontManager", "font"}, {"ModelManager", "models"}, {"Minecraft.<init>", "mc-init"},
            {"URLClassPath", "jarread"}, {"JarFile", "jarread"}, {"ZipFile", "jarread"}, {"GenLoader.loadClass", "classload-other"}};
    volatile boolean stop;
    int samples;

    Sampler() {
        super("vellum-sampler");
        setDaemon(true);
    }

    @Override
    public void run() {
        while (!stop) {
            for (var e : Thread.getAllStackTraces().entrySet()) {
                Thread t = e.getKey();
                String n = t.getName();
                if (!(n.equals("Render thread") || n.equals("boot") || n.startsWith("Worker-Main") || n.startsWith("Server thread"))) {
                    continue;
                }
                StackTraceElement[] st = e.getValue();
                if (st.length == 0 || t.getState() != Thread.State.RUNNABLE) {
                    continue;
                }
                samples++;
                byThread.merge(n.startsWith("Worker-Main") ? "Worker-Main" : n, 1, Integer::sum);
                top.merge(st[0].getClassName() + "." + st[0].getMethodName(), 1, Integer::sum);
                String o = null;
                for (StackTraceElement f : st) {
                    String m = f.getClassName() + "." + f.getMethodName();
                    for (String[] r : RULES) {
                        if (m.contains(r[0])) {
                            o = r[1];
                            break;
                        }
                    }
                    if (o != null) {
                        break;
                    }
                }
                if (o == null) {
                    o = "other:" + st[st.length > 6 ? 6 : st.length - 1].getClassName();
                }
                for (StackTraceElement f : st) {
                    String c = f.getClassName();
                    if (c.startsWith("net.minecraft.client.renderer.texture") || c.startsWith("com.mojang.blaze3d.platform.NativeImage")
                            || c.startsWith("org.lwjgl.stb") || c.startsWith("net.minecraft.client.resources.model")
                            || c.startsWith("net.minecraft.server.packs") || c.startsWith("net.minecraft.client.gui.font")) {
                        sprite.merge((n.startsWith("Worker-Main") ? "W " : "R ") + c.substring(c.lastIndexOf('.') + 1) + "." + f.getMethodName(),
                                1, Integer::sum);
                        break;
                    }
                }
                for (int i = 0; i < st.length; i++) {
                    if (st[i].getMethodName().equals("invokeEntrypoints")) {
                        String modPkg = "?";
                        for (int j = 0; j < i; j++) {
                            String c = st[j].getClassName();
                            if (c.startsWith("java.") || c.startsWith("jdk.") || c.startsWith("sun.") || c.startsWith("ModLoader")
                                    || c.startsWith("BootLoop") || c.startsWith("net.fabricmc.loader") || c.startsWith("net.minecraft")
                                    || c.startsWith("com.mojang") || c.startsWith("it.unimi") || c.startsWith("com.google")
                                    || c.startsWith("org.lwjgl") || c.startsWith("org.slf4j") || c.startsWith("org.apache")) {
                                continue;
                            }
                            String[] parts = c.split("\\.");
                            modPkg = String.join(".", java.util.Arrays.copyOf(parts, Math.min(4, parts.length)));
                            break;
                        }
                        entry.merge(modPkg, 1, Integer::sum);
                        if (modPkg.startsWith("xaero.lib.patreon")) {
                            StringBuilder sb = new StringBuilder();
                            for (int k = 0; k < Math.min(st.length, 30); k++) {
                                sb.append(st[k].getClassName()).append('.').append(st[k].getMethodName()).append(" < ");
                            }
                            patreon.merge(sb.toString(), 1, Integer::sum);
                        }
                        break;
                    }
                }
                String org = "?";
                for (int i = st.length - 1; i >= 0; i--) {
                    String c = st[i].getClassName();
                    if (c.startsWith("java.") || c.startsWith("jdk.") || c.startsWith("sun.") || c.startsWith("net.minecraft.util.Util")
                            || c.startsWith("com.google.") || c.startsWith("ClientLoop") || c.startsWith("net.minecraft.client.main")
                            || c.equals("net.minecraft.client.Minecraft") || c.startsWith("net.minecraft.client.Minecraft$")
                            || c.startsWith("net.minecraft.server.packs.resources.SimpleReloadInstance")) {
                        continue;
                    }
                    org = c.length() > 70 ? c.substring(0, 70) : c;
                    break;
                }
                origin.merge((n.startsWith("Worker-Main") ? "W " : "R ") + org, 1, Integer::sum);
                owner.merge((n.startsWith("Worker-Main") ? "W " : "R ") + o, 1, Integer::sum);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                return;
            }
        }
    }

    void report(java.io.PrintStream out) {
        stop = true;
        out.println("  sampler: " + samples + " samples " + byThread);
        print(out, "top", top);
        print(out, "owner", owner);
        print(out, "origin", origin);
        print(out, "sprite", sprite);
        print(out, "entry", entry);
        print(out, "patreon", patreon);
    }

    static void print(java.io.PrintStream out, String label, Map<String, Integer> m) {
        m.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(30)
                .forEach(e -> out.println("    " + label + " " + e.getValue() + " " + e.getKey()));
    }
}
