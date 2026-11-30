import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;
import vellum.link.LinkContext;
import vellum.link.LinkOwner;

public class LinkSwapTest {
    static final String BASE = """
            package demo;
            public class Base {
                protected String name;
                public Base(String n) { name = n; }
                public String describe() { return "base:" + name; }
            }
            """;

    static String target(String bump, String stat, String priv, String lam, String sup, String thrower, String extra) {
        return """
                package demo;
                import java.util.function.Supplier;
                public class T extends Base {
                    private int count;
                    public String tag = "t";
                    public T() { super("base"); }
                    public int bump(int by) { %s }
                    public static String who() { %s }
                    private int priv(int x) { %s }
                    public int callPriv(int y) { return priv(y); }
                    public Supplier<String> lam() { return () -> %s; }
                    @Override public String describe() { %s }
                    public synchronized long sync(long a, double b) { return (long) (a + b) + count; }
                    public int boom(int x) { %s }
                    public static long wide(long a, int b, double c, String d, int[] e) { return a + b + (long) c + d.length() + e.length; }
                    %s
                }
                """.formatted(bump, stat, priv, lam, sup, thrower, extra);
    }

    static final String V1 = target("count += by; return count;", "return \"v1\";", "return x + 1;", "\"L1:\" + count",
            "return \"T1/\" + super.describe();", "if (x < 0) throw new IllegalStateException(\"neg\"); return x;", "");
    static final String V2 = target("count += by * 10; return count;", "return \"v2\";", "return x + 100;", "\"L2:\" + count",
            "return \"T2/\" + super.describe();", "throw new IllegalArgumentException(\"v2\");", "");
    static final String V3 = target("count += by; return count;", "return \"v1\";", "return x + 1;", "\"L1:\" + count",
            "return \"T1/\" + super.describe();", "return x;", "public int extra() { return 7; }");

    static final class LinkLoader extends ClassLoader implements LinkOwner {
        final LinkContext context = new LinkContext();
        final byte[] bytes;

        LinkLoader(ClassLoader parent, byte[] bytes) {
            super(parent);
            this.bytes = bytes;
        }

        @Override
        public LinkContext linkContext() {
            return context;
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(n)) {
                if (n.equals("demo.T")) {
                    Class<?> c = findLoadedClass(n);
                    if (c == null) {
                        byte[] shell = context.shell(n, bytes, this);
                        c = defineClass(n, shell, 0, shell.length);
                    }
                    return c;
                }
                return super.loadClass(n, resolve);
            }
        }
    }

    static byte[] compileT(String source) throws Exception {
        Path out = MixinTestSupport.compile(MixinTestSupport.sources("demo.Base", BASE, "demo.T", source));
        return Files.readAllBytes(out.resolve("demo/T.class"));
    }

    public static void main(String[] args) throws Exception {
        Path out = MixinTestSupport.compile(MixinTestSupport.sources("demo.Base", BASE, "demo.T", V1));
        byte[] v1 = Files.readAllBytes(out.resolve("demo/T.class"));
        byte[] v2 = compileT(V2);
        byte[] v3 = compileT(V3);
        URLClassLoader parent = new URLClassLoader(new URL[]{out.toUri().toURL()}, LinkSwapTest.class.getClassLoader());
        LinkLoader loader = new LinkLoader(parent, v1);
        Class<?> t = loader.loadClass("demo.T");
        Object inst = t.getConstructor().newInstance();

        MixinTestSupport.run("shell behaves like the original", () -> {
            MixinTestSupport.eq("bump 1", 2, t.getMethod("bump", int.class).invoke(inst, 2));
            MixinTestSupport.eq("bump 2", 5, t.getMethod("bump", int.class).invoke(inst, 3));
            MixinTestSupport.eq("static", "v1", t.getMethod("who").invoke(null));
            MixinTestSupport.eq("private", 2, t.getMethod("callPriv", int.class).invoke(inst, 1));
            MixinTestSupport.eq("super call", "T1/base:base", t.getMethod("describe").invoke(inst));
            MixinTestSupport.eq("wide types", 8L, t.getMethod("sync", long.class, double.class).invoke(inst, 1L, 2.5));
            MixinTestSupport.eq("wide static", 1L + 2 + 3 + 2 + 1, t.getMethod("wide", long.class, int.class, double.class, String.class, int[].class)
                    .invoke(null, 1L, 2, 3.5, "ab", new int[]{1}));
            MixinTestSupport.check("synchronized flag kept", java.lang.reflect.Modifier.isSynchronized(t.getMethod("sync", long.class, double.class).getModifiers()));
            try {
                t.getMethod("boom", int.class).invoke(inst, -1);
                MixinTestSupport.check("exception propagates", false);
            } catch (java.lang.reflect.InvocationTargetException e) {
                MixinTestSupport.eq("exception propagates", "neg", e.getCause().getMessage());
            }
            return null;
        });

        @SuppressWarnings("unchecked")
        Supplier<String> before = (Supplier<String>) t.getMethod("lam").invoke(inst);
        MixinTestSupport.eq("lambda before swap", "L1:5", before.get());

        LinkContext.SwapResult r = loader.context.swap("demo.T", v2);
        MixinTestSupport.check("swap accepted: " + r, r.ok());
        MixinTestSupport.eq("swapped methods", 6, r.swapped().size());

        MixinTestSupport.run("behaviour after swap", () -> {
            MixinTestSupport.eq("state kept, new code", 15, t.getMethod("bump", int.class).invoke(inst, 1));
            MixinTestSupport.eq("static swapped", "v2", t.getMethod("who").invoke(null));
            MixinTestSupport.eq("private swapped", 101, t.getMethod("callPriv", int.class).invoke(inst, 1));
            MixinTestSupport.eq("super call swapped", "T2/base:base", t.getMethod("describe").invoke(inst));
            MixinTestSupport.eq("old lambda object sees new body", "L2:15", before.get());
            MixinTestSupport.eq("field untouched", "t", t.getField("tag").get(inst));
            try {
                t.getMethod("boom", int.class).invoke(inst, 1);
                MixinTestSupport.check("new exception", false);
            } catch (java.lang.reflect.InvocationTargetException e) {
                MixinTestSupport.eq("new exception", "v2", e.getCause().getMessage());
            }
            return null;
        });

        LinkContext.SwapResult s = loader.context.swap("demo.T", v3);
        MixinTestSupport.check("structural change refused: " + s, !s.ok() && s.structural());
        MixinTestSupport.eq("still v2 after refused swap", "v2", t.getMethod("who").invoke(null));

        MixinTestSupport.run("200 swaps stay flat", () -> {
            var cl = ManagementFactory.getClassLoadingMXBean();
            byte[][] versions = {v1, v2};
            for (int i = 0; i < 20; i++) {
                loader.context.swap("demo.T", versions[i % 2]);
            }
            System.gc();
            long loaded0 = cl.getLoadedClassCount();
            long unloaded0 = cl.getUnloadedClassCount();
            long t0 = System.nanoTime();
            for (int i = 0; i < 200; i++) {
                LinkContext.SwapResult x = loader.context.swap("demo.T", versions[i % 2]);
                if (!x.ok()) {
                    throw new IllegalStateException(x.toString());
                }
                t.getMethod("who").invoke(null);
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            for (int i = 0; i < 5; i++) {
                System.gc();
                Thread.sleep(100);
            }
            long grew = cl.getLoadedClassCount() - loaded0;
            long freed = cl.getUnloadedClassCount() - unloaded0;
            System.out.println("  200 swaps in " + ms + " ms, loaded +" + grew + ", unloaded +" + freed);
            MixinTestSupport.check("class count flat (+" + grew + ")", grew < 30);
            MixinTestSupport.check("old impls unloaded (" + freed + ")", freed >= 150);
            return null;
        });

        MixinTestSupport.run("calls during swaps", () -> {
            byte[][] versions = {v1, v2};
            Throwable[] failure = {null};
            boolean[] stop = {false};
            Thread caller = new Thread(() -> {
                try {
                    Object o = t.getConstructor().newInstance();
                    while (!stop[0]) {
                        t.getMethod("bump", int.class).invoke(o, 1);
                        t.getMethod("callPriv", int.class).invoke(o, 1);
                    }
                } catch (Throwable e) {
                    failure[0] = e;
                }
            });
            caller.start();
            for (int i = 0; i < 100; i++) {
                LinkContext.SwapResult x = loader.context.swap("demo.T", versions[i % 2]);
                if (!x.ok()) {
                    throw new IllegalStateException(x.toString());
                }
            }
            stop[0] = true;
            caller.join();
            MixinTestSupport.check("no failure while swapping: " + failure[0], failure[0] == null);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
