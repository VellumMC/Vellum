import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

public class InjectKitTest {
    static Path compile(Map<String, String> sources, boolean debug) throws Exception {
        Path dir = Files.createTempDirectory("injecttest");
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
            List<String> opts = new ArrayList<>(List.of("--release", "25", "-cp", System.getProperty("java.class.path"), "-d", out.toString()));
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

    static MixinTestSupport.Woven weave(Map<String, String> sources, String target, String... mixins) throws Exception {
        return weave(false, false, sources, target, mixins);
    }

    static MixinTestSupport.Woven weaveDebug(Map<String, String> sources, String target, String... mixins) throws Exception {
        return weave(true, false, sources, target, mixins);
    }

    static MixinTestSupport.Woven weaveClinit(Map<String, String> sources, String target, String... mixins) throws Exception {
        return weave(false, true, sources, target, mixins);
    }

    static MixinTestSupport.Woven weave(boolean debug, boolean clinit, Map<String, String> sources, String target, String... mixins)
            throws Exception {
        Path out = compile(sources, debug);
        URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, InjectKitTest.class.getClassLoader());
        byte[] targetBytes = Files.readAllBytes(out.resolve(target.replace('.', '/') + ".class"));
        List<MixinSpec.MixinInfo> infos = new ArrayList<>();
        int order = 0;
        for (String m : mixins) {
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(out.resolve(m.replace('.', '/') + ".class")));
            info.order = order++;
            infos.add(info);
        }
        byte[] woven = clinit ? weaveWithClinit(targetBytes, infos, resources) : MixinWeaver.weave(targetBytes, infos, resources, System.err);
        var loader = new MixinTestSupport.TestLoader(resources, target, woven);
        return new MixinTestSupport.Woven(loader.loadClass(target), loader);
    }

    static byte[] weaveWithClinit(byte[] targetBytes, List<MixinSpec.MixinInfo> mixins, ClassLoader loader) {
        List<MixinSpec.MixinInfo> ordered = new ArrayList<>(mixins);
        ordered.sort(Comparator.comparingInt((MixinSpec.MixinInfo m) -> m.priority).thenComparingInt(m -> m.order));
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.defaultResolver().orElse(ClassHierarchyResolver.ofResourceParsing(loader))));
        ClassModel target = cf.parse(targetBytes);
        byte[] bytes = cf.transformClass(target, MergeFeatures.merge(new WeaveContext(cf, target, ordered, loader, System.err)));
        for (InjectionKind kind : MixinKinds.all()) {
            target = cf.parse(bytes);
            WeaveContext ctx = new WeaveContext(cf, target, ordered, loader, System.err);
            List<MixinSpec.Handler> kindHandlers = new ArrayList<>();
            for (MixinSpec.Handler h : ctx.handlers()) {
                if (kind.handles(h.annotation())) {
                    kindHandlers.add(h);
                }
            }
            if (kindHandlers.isEmpty()) {
                continue;
            }
            ClassTransform patch = (cb, ce) -> {
                if (ce instanceof MethodModel m && m.code().isPresent()) {
                    List<MixinSpec.Handler> mine = new ArrayList<>();
                    for (MixinSpec.Handler h : kindHandlers) {
                        if (MixinWeaver.selects(h, m, ctx.target)) {
                            mine.add(h);
                        }
                    }
                    if (!mine.isEmpty()) {
                        var tm = new MixinSpec.TargetMethod(ctx.targetDesc, m, m.flags().has(java.lang.reflect.AccessFlag.STATIC),
                                m.methodTypeSymbol(), m.methodName().stringValue());
                        var transform = kind.transform(ctx, tm, m.code().get(), mine);
                        if (transform != null) {
                            cb.transformMethod(m, MethodTransform.transformingCode(transform));
                            return;
                        }
                    }
                }
                cb.with(ce);
            };
            ClassTransform extra = ClassTransform.endHandler(cb -> kind.addMembers(ctx, cb, kindHandlers));
            bytes = cf.transformClass(target, patch.andThen(extra));
        }
        return bytes;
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

    static String out(Callable<?> body) throws Exception {
        return MixinTestSupport.captureOut(body);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("kit compiles with debug info", () -> {
            Path p = compile(MixinTestSupport.sources("k.A", "package k; public class A { int f(int x) { int y = x + 1; return y; } }"), true);
            ClassModel m = ClassFile.of().parse(Files.readAllBytes(p.resolve("k/A.class")));
            boolean lvt = false;
            for (MethodModel mm : m.methods()) {
                if (mm.code().isPresent()) {
                    lvt |= mm.code().get().elementList().stream().anyMatch(e -> e instanceof java.lang.classfile.instruction.LocalVariable);
                }
            }
            MixinTestSupport.check("debug compile has a local variable table", lvt);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
