import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;

public final class WeaveSurvey {
    private WeaveSurvey() {
    }

    public static void main(String[] args) throws Exception {
        Path mods = Path.of(args[0]);
        Path root = Path.of(args[1]);
        String env = args.length > 2 ? args[2] : "client";
        String only = args.length > 3 ? args[3] : null;
        List<URL> urls = new ArrayList<>();
        urls.add(root.resolve("client.jar").toUri().toURL());
        try (Stream<Path> s = Files.walk(root.resolve("libraries"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".jar")).sorted().toList()) {
                urls.add(p.toUri().toURL());
            }
        }
        BootLoop.GenLoader game = new BootLoop.GenLoader(urls.toArray(new URL[0]), WeaveSurvey.class.getClassLoader(),
                new URLClassLoader(urls.toArray(new URL[0]), WeaveSurvey.class.getClassLoader()));
        Thread.currentThread().setContextClassLoader(game);
        List<URLClassLoader> loaders = new ArrayList<>();
        PrintStream quiet = new PrintStream(PrintStream.nullOutputStream());
        MixinWeaver.Registry registry = ModLoader.load(mods, game, List.of("main", env), loaders, System.out, false);
        List<URL> all = new ArrayList<>(urls);
        for (URLClassLoader l : loaders) {
            all.addAll(List.of(l.getURLs()));
        }
        URLClassLoader verify = new URLClassLoader(all.toArray(new URL[0]), WeaveSurvey.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] g = MergeInner.generated(name);
                if (g == null) {
                    URL u = findResource(name.replace('.', '/') + ".class");
                    if (u == null) {
                        throw new ClassNotFoundException(name);
                    }
                    try (var in = u.openStream()) {
                        g = in.readAllBytes();
                    } catch (java.io.IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
                return defineClass(name, g, 0, g.length);
            }
        };
        java.util.Set<String> checked = new java.util.HashSet<>();
        Map<String, String> failures = new TreeMap<>();
        int ok = 0;
        Map<String, String> access = new TreeMap<>();
        int accessBefore = 0;
        MemberWideningScan.Hierarchy hierarchy = registry.widening.hierarchy();
        for (Map.Entry<String, List<MixinSpec.MixinInfo>> e : new TreeMap<>(registry.byTarget).entrySet()) {
            String target = e.getKey();
            if (only != null && !target.contains(only)) {
                continue;
            }
            byte[] bytes;
            try (var in = game.getResourceAsStream(target + ".class")) {
                if (in == null) {
                    failures.put(target, "target class not found");
                    continue;
                }
                bytes = in.readAllBytes();
            }
            try {
                byte[] rewritten = BootLoop.rewrite(bytes, game);
                byte[] woven = MixinWeaver.weave(rewritten, e.getValue(), game, quiet);
                List<String> before = MemberWidening.violations(hierarchy, woven, rewritten, target, null);
                List<String> after = MemberWidening.violations(hierarchy, woven, rewritten, target, registry.widening);
                accessBefore += before.size();
                if (!before.isEmpty()) {
                    System.out.println("WIDENED " + target.replace('/', '.') + " :: " + String.join("; ", before));
                }
                if (!after.isEmpty()) {
                    access.put(target, String.join("; ", after));
                }
                if (System.getProperty("survey.dump") != null) {
                    Path dump = Path.of(System.getProperty("survey.dump"), target + ".class");
                    Files.createDirectories(dump.getParent());
                    Files.write(dump, woven);
                }
                StringWriter sw = new StringWriter();
                CheckClassAdapter.verify(new ClassReader(woven), verify, false, new PrintWriter(sw));
                for (String g : MergeInner.generatedNames()) {
                    if (checked.add(g)) {
                        CheckClassAdapter.verify(new ClassReader(MergeInner.generated(g)), verify, false, new PrintWriter(sw));
                    }
                }
                String report = sw.toString();
                if (report.isEmpty()) {
                    ok++;
                } else {
                    failures.put(target, "VERIFY " + firstLines(report));
                }
            } catch (Throwable t) {
                Throwable r = t;
                String msg = String.valueOf(t);
                failures.put(target, "WEAVE " + (msg.length() > 400 ? msg.substring(0, 400) : msg));
            }
        }
        System.out.println("SURVEY targets=" + registry.byTarget.size() + " ok=" + ok + " failed=" + failures.size() + " innerClasses=" + MergeInner.generatedNames().size());
        for (var f : failures.entrySet()) {
            System.out.println("FAIL " + f.getKey().replace('/', '.') + " :: " + f.getValue());
        }
        System.out.println("ACCESS before=" + accessBefore + " widened classes=" + registry.widening.widenedClasses().size()
                + " after, targets with inaccessible refs=" + access.size());
        for (var f : access.entrySet()) {
            System.out.println("ACCESS " + f.getKey().replace('/', '.') + " :: " + f.getValue());
        }
        System.exit(0);
    }

    static String firstLines(String report) {
        String[] lines = report.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 3); i++) {
            sb.append(lines[i].strip()).append(" | ");
        }
        return sb.toString();
    }
}
