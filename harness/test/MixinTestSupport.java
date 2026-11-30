import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

final class MixinTestSupport {
    private MixinTestSupport() {
    }

    static final class Woven {
        final Class<?> target;
        final ClassLoader loader;

        Woven(Class<?> target, ClassLoader loader) {
            this.target = target;
            this.loader = loader;
        }

        Object invokeStatic(String name, Object... args) throws Exception {
            return call(null, name, args);
        }

        Object newInstance(Object... args) throws Exception {
            for (var c : target.getDeclaredConstructors()) {
                if (c.getParameterCount() == args.length) {
                    c.setAccessible(true);
                    return c.newInstance(args);
                }
            }
            throw new NoSuchMethodException("constructor with " + args.length + " arguments");
        }

        Object call(Object instance, String name, Object... args) throws Exception {
            for (Method m : target.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    try {
                        return m.invoke(instance, args);
                    } catch (InvocationTargetException e) {
                        if (e.getCause() instanceof Exception ex) {
                            throw ex;
                        }
                        throw e;
                    }
                }
            }
            throw new NoSuchMethodException(name);
        }

        Object get(Object instance, String field) throws Exception {
            var f = target.getDeclaredField(field);
            f.setAccessible(true);
            return f.get(instance);
        }
    }

    static final class TestLoader extends ClassLoader {
        private final String name;
        private final byte[] bytes;

        TestLoader(ClassLoader parent, String name, byte[] bytes) {
            super(parent);
            this.name = name;
            this.bytes = bytes;
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(n)) {
                if (n.equals(name)) {
                    Class<?> c = findLoadedClass(n);
                    if (c == null) {
                        c = defineClass(n, bytes, 0, bytes.length);
                    }
                    return c;
                }
                return super.loadClass(n, resolve);
            }
        }
    }

    static Path compile(Map<String, String> sources) throws Exception {
        Path dir = Files.createTempDirectory("mixintest");
        Path src = dir.resolve("src");
        Path out = dir.resolve("classes");
        Files.createDirectories(out);
        List<Path> files = new ArrayList<>();
        for (var e : sources.entrySet()) {
            Path p = src.resolve(e.getKey().replace('.', '/') + ".java");
            Files.createDirectories(p.getParent());
            Files.writeString(p, e.getValue());
            files.add(p);
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = javac.getStandardFileManager(diagnostics, null, null)) {
            var units = fm.getJavaFileObjectsFromPaths(files);
            var task = javac.getTask(null, fm, diagnostics, List.of("--release", "25", "-cp", System.getProperty("java.class.path"), "-d", out.toString()), null, units);
            if (!task.call()) {
                StringBuilder sb = new StringBuilder("compile failed:\n");
                for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                    sb.append(d).append('\n');
                }
                throw new IllegalStateException(sb.toString());
            }
        }
        return out;
    }

    static Woven weave(Map<String, String> sources, String targetClass, String... mixinClasses) throws Exception {
        Path out = compile(sources);
        URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, MixinTestSupport.class.getClassLoader());
        byte[] targetBytes = Files.readAllBytes(out.resolve(targetClass.replace('.', '/') + ".class"));
        List<MixinSpec.MixinInfo> infos = new ArrayList<>();
        int order = 0;
        for (String m : mixinClasses) {
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(out.resolve(m.replace('.', '/') + ".class")));
            if (info == null) {
                throw new IllegalStateException(m + " has no @Mixin");
            }
            info.order = order++;
            infos.add(info);
        }
        byte[] woven = MixinWeaver.weave(targetBytes, infos, resources, System.err);
        TestLoader loader = new TestLoader(resources, targetClass, woven);
        return new Woven(loader.loadClass(targetClass), loader);
    }

    static Map<String, String> sources(String... namesAndSources) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < namesAndSources.length; i += 2) {
            m.put(namesAndSources[i], namesAndSources[i + 1]);
        }
        return m;
    }

    static String captureOut(Callable<?> body) throws Exception {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true));
        try {
            body.call();
        } finally {
            System.setOut(old);
        }
        return buf.toString().replace("\r", "");
    }

    static int passed;
    static int failed;

    static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("PASS " + name);
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    static void eq(String name, Object expected, Object actual) {
        boolean ok = java.util.Objects.equals(expected, actual);
        if (!ok) {
            System.out.println("  expected: " + expected + "\n  actual:   " + actual);
        }
        check(name, ok);
    }

    static void run(String name, Callable<?> body) {
        try {
            body.call();
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL " + name + " threw " + t);
            t.printStackTrace(System.out);
        }
    }

    static int finish() {
        System.out.println(passed + " passed, " + failed + " failed");
        return failed == 0 ? 0 : 1;
    }
}
