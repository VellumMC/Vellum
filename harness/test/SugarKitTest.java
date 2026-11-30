import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

public class SugarKitTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";
                public int field = 5;

                public static void log(String s) {
                    trace += s + ";";
                }

                public static String take() {
                    String t = trace;
                    trace = "";
                    return t;
                }

                public int calc(int a, long b) {
                    int x = a * 2;
                    double d = b + 0.5;
                    String s = "v" + x;
                    int y = x + 1;
                    log(s);
                    return x + y + (int) d;
                }

                public static int stat(int a, String t) {
                    int n = a + 1;
                    String u = t + n;
                    log(u);
                    return n;
                }

                public int multi(int a) {
                    int k = a * 10;
                    if (a > 0) {
                        log("pos");
                        return a + k;
                    }
                    log("neg");
                    return -a + k;
                }

                public void flow(int a) {
                    int k = a * 3;
                    log("f");
                    log("g");
                    log("k" + k);
                }

                public String kinds(int i, long l, float f, double d, boolean z, byte b, short sh, char c, String s) {
                    log("k");
                    return i + "," + l + "," + f + "," + d + "," + z + "," + b + "," + sh + "," + c + "," + s;
                }

                public int twoInts(int a, int b) {
                    int c = a + b;
                    int d = c * 2;
                    log("t");
                    return c + d;
                }

                public int sum(int a, int b) {
                    int c = a + b;
                    int d = c * 2;
                    return c + d;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import com.llamalad7.mixinextras.sugar.Cancellable;
            import com.llamalad7.mixinextras.sugar.Coerce;
            import com.llamalad7.mixinextras.sugar.Local;
            import com.llamalad7.mixinextras.sugar.Share;
            import com.llamalad7.mixinextras.sugar.ref.*;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class NAME {
            """;

    static Map<String, String> sources(String... bodies) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("demo.Target", TARGET);
        for (int i = 0; i < bodies.length; i++) {
            String name = i == 0 ? "TargetMixin" : "TargetMixin" + (i + 1);
            m.put("demo." + name, HEADER.replace("NAME", name) + bodies[i] + "}\n");
        }
        return m;
    }

    static String[] mixinNames(int n) {
        String[] out = new String[n];
        for (int i = 0; i < n; i++) {
            out[i] = "demo." + (i == 0 ? "TargetMixin" : "TargetMixin" + (i + 1));
        }
        return out;
    }

    static MixinTestSupport.Woven weave(String... bodies) throws Exception {
        return weave(true, bodies);
    }

    static MixinTestSupport.Woven weave(boolean debug, String... bodies) throws Exception {
        Path out = compile(sources(bodies), debug);
        URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, SugarKitTest.class.getClassLoader());
        byte[] targetBytes = Files.readAllBytes(out.resolve("demo/Target.class"));
        List<MixinSpec.MixinInfo> infos = new ArrayList<>();
        int order = 0;
        for (String m : mixinNames(bodies.length)) {
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(out.resolve(m.replace('.', '/') + ".class")));
            info.order = order++;
            infos.add(info);
        }
        byte[] woven = MixinWeaver.weave(targetBytes, infos, resources, System.err);
        if (System.getProperty("sugar.dump") != null) {
            Files.write(Path.of(System.getProperty("sugar.dump")), woven);
        }
        var loader = new MixinTestSupport.TestLoader(resources, "demo.Target", woven);
        return new MixinTestSupport.Woven(loader.loadClass("demo.Target"), loader);
    }

    static Path compile(Map<String, String> sources, boolean debug) throws Exception {
        Path dir = Files.createTempDirectory("sugartest");
        Path out = dir.resolve("classes");
        Files.createDirectories(out);
        List<Path> files = new ArrayList<>();
        for (var e : sources.entrySet()) {
            Path p = dir.resolve("src").resolve(e.getKey().replace('.', '/') + ".java");
            Files.createDirectories(p.getParent());
            Files.writeString(p, e.getValue());
            files.add(p);
        }
        var javac = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var fm = javac.getStandardFileManager(diagnostics, null, null)) {
            List<String> opts = new ArrayList<>(List.of("--release", "25", "-parameters", "-cp", System.getProperty("java.class.path"), "-d", out.toString()));
            if (debug) {
                opts.add("-g");
            }
            if (!javac.getTask(null, fm, diagnostics, opts, null, fm.getJavaFileObjectsFromPaths(files)).call()) {
                StringBuilder sb = new StringBuilder("compile failed:\n");
                for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                    sb.append(d).append('\n');
                }
                throw new IllegalStateException(sb.toString());
            }
        }
        return out;
    }

    static String error(Callable<?> body) {
        try {
            body.call();
            return null;
        } catch (Throwable t) {
            Throwable c = t;
            while (c.getCause() != null && !(c instanceof MixinSpec.MixinError)) {
                c = c.getCause();
            }
            return c.getClass().getSimpleName() + ": " + c.getMessage();
        }
    }

    static String take(MixinTestSupport.Woven w) throws Exception {
        return (String) w.invokeStatic("take");
    }

    static MethodModel handler(String body, String name) throws Exception {
        Path out = compile(sources(body), true);
        var cm = ClassFile.of().parse(Files.readAllBytes(out.resolve("demo/TargetMixin.class")));
        for (MethodModel m : cm.methods()) {
            if (m.methodName().equalsString(name)) {
                return m;
            }
        }
        throw new IllegalStateException(name);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("leading counts non sugar parameters", () -> {
            String body = """
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void a(int a, long b, CallbackInfoReturnable<Integer> cir) {
                    }

                    @Inject(method = "calc", at = @At("HEAD"))
                    private void b(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 0) int x, @Share("k") LocalIntRef r) {
                    }

                    @Inject(method = "calc", at = @At("HEAD"))
                    private void c(@Local(ordinal = 0) int x) {
                    }

                    @Inject(method = "calc", at = @At("HEAD"))
                    private void d(int a, @Coerce Object o) {
                    }
                    """;
            MixinTestSupport.eq("plain handler", 3, Sugar.leading(handler(body, "a")));
            MixinTestSupport.check("plain handler has no sugar", !Sugar.present(handler(body, "a")));
            MixinTestSupport.eq("sugar after callback info", 1, Sugar.leading(handler(body, "b")));
            MixinTestSupport.check("sugar present", Sugar.present(handler(body, "b")));
            MixinTestSupport.eq("all sugar", 0, Sugar.leading(handler(body, "c")));
            MixinTestSupport.eq("coerce counts as sugar", 1, Sugar.leading(handler(body, "d")));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
