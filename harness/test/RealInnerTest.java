import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.net.URL;
import java.net.URLClassLoader;

public class RealInnerTest {
    static final String TARGET = """
            package demo;

            public class Target {
                private int secret = 42;
                private String label = "t";
                public int hits;

                public String name() {
                    return "target";
                }

                public int run(int x) {
                    return x + secret;
                }

                private String hidden(String a) {
                    return "hidden:" + a;
                }
            }
            """;

    static final String IFACE = """
            package demo;

            public interface Named {
                String id();
            }
            """;

    static final String HEAD = """
            import java.util.function.*;
            import org.spongepowered.asm.mixin.*;
            import org.spongepowered.asm.mixin.injection.*;
            import org.spongepowered.asm.mixin.injection.callback.*;

            """;

    static final class Gen extends ClassLoader {
        final String name;
        final byte[] bytes;

        Gen(ClassLoader parent, String name, byte[] bytes) {
            super(parent);
            this.name = name;
            this.bytes = bytes;
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(n)) {
                Class<?> c = findLoadedClass(n);
                if (c != null) {
                    return c;
                }
                byte[] b = n.equals(name) ? bytes : MergeInner.generated(n);
                if (b != null) {
                    return defineClass(n, b, 0, b.length);
                }
                return super.loadClass(n, resolve);
            }
        }
    }

    static MixinTestSupport.Woven weave(String... namesAndSources) throws Exception {
        Map<String, String> all = MixinTestSupport.sources("demo.Target", TARGET, "demo.Named", IFACE);
        List<String> mixins = new ArrayList<>();
        for (int i = 0; i < namesAndSources.length; i += 2) {
            String n = namesAndSources[i];
            all.put(n, "package " + n.substring(0, n.lastIndexOf('.')) + ";\n" + HEAD + "import demo.*;\n" + namesAndSources[i + 1]);
            mixins.add(namesAndSources[i]);
        }
        Path out = MixinTestSupport.compile(all);
        URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, MixinTestSupport.class.getClassLoader());
        List<MixinSpec.MixinInfo> infos = new ArrayList<>();
        int order = 0;
        for (String m : mixins) {
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(out.resolve(m.replace('.', '/') + ".class")));
            info.order = order++;
            infos.add(info);
        }
        byte[] woven = MixinWeaver.weave(Files.readAllBytes(out.resolve("demo/Target.class")), infos, resources, System.err);
        Gen loader = new Gen(resources, "demo.Target", woven);
        return new MixinTestSupport.Woven(loader.loadClass("demo.Target"), loader);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("anonymous class in a handler", () -> {
            var w = weave("demo.AnonMixin", """
                    @Mixin(Target.class)
                    public abstract class AnonMixin {
                        @Shadow private int secret;
                        @Shadow public int hits;
                        @Shadow public abstract String name();
                        private String twice() { return name() + name(); }

                        @Inject(method = "run", at = @At("HEAD"), cancellable = true)
                        private void onRun(int x, CallbackInfoReturnable<Integer> cir) {
                            Supplier<String> s = new Supplier<>() {
                                public String get() {
                                    hits++;
                                    return twice() + secret + AnonMixin.this.name();
                                }
                            };
                            cir.setReturnValue(s.get().length() + x);
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("anon result", ("targettarget42target").length() + 5, w.call(t, "run", 5));
            MixinTestSupport.eq("anon touched field", 1, w.get(t, "hits"));
            return null;
        });

        MixinTestSupport.run("named inner and static nested classes", () -> {
            var w = weave("demo.NestMixin", """
                    @Mixin(Target.class)
                    public abstract class NestMixin {
                        @Shadow private int secret;
                        @Shadow public int hits;
                        @Shadow private String hidden(String a) { return null; }
                        @Unique private int bonus = 7;

                        class Bumper {
                            private final int by;
                            Bumper(int by) { this.by = by; }
                            int bump() { hits += by; secret += bonus; return secret + hits; }
                            String shout() { return hidden("x"); }
                        }

                        static final class Holder {
                            static int created;
                            final int v;
                            Holder(int v) { this.v = v; created++; }
                        }

                        @Inject(method = "run", at = @At("HEAD"), cancellable = true)
                        private void onRun(int x, CallbackInfoReturnable<Integer> cir) {
                            Bumper b = new Bumper(x);
                            Holder h = new Holder(3);
                            cir.setReturnValue(b.bump() * 100 + h.v + Holder.created + b.shout().length());
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("inner result", (49 + 2) * 100 + 3 + 1 + "hidden:x".length(), w.call(t, "run", 2));
            return null;
        });

        MixinTestSupport.run("lambda and interface inside an inner class", () -> {
            var w = weave("demo.LamMixin", """
                    @Mixin(Target.class)
                    public abstract class LamMixin {
                        @Shadow private String label;
                        @Shadow public abstract String name();

                        class Tag implements Named, Supplier<String> {
                            public String id() { return label + "!"; }
                            public String get() {
                                Function<String, String> f = s -> s + name() + LamMixin.this.label;
                                return f.apply(id());
                            }
                        }

                        @Inject(method = "name", at = @At("HEAD"), cancellable = true)
                        private void onName(CallbackInfoReturnable<String> cir) {
                            if (label.equals("t")) {
                                label = "u";
                                Tag tag = new Tag();
                                Named n = tag;
                                cir.setReturnValue(tag.get() + n.id());
                            }
                        }
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("lambda in inner", "u!targetuu!", w.call(t, "name"));
            return null;
        });

        MixinTestSupport.run("two mixins with equal simple names share a target", () -> {
            var w = weave(
                    "demo.a.PairMixin", "@Mixin(Target.class) public abstract class PairMixin { @Shadow public int hits;"
                            + " @Inject(method = \"run\", at = @At(\"HEAD\")) private void h1(int x, CallbackInfoReturnable<Integer> cir) {"
                            + " Runnable r = new Runnable() { public void run() { hits += 1; } }; r.run(); } }",
                    "demo.b.PairMixin", "@Mixin(Target.class) public abstract class PairMixin { @Shadow public int hits;"
                            + " @Inject(method = \"run\", at = @At(\"HEAD\")) private void h2(int x, CallbackInfoReturnable<Integer> cir) {"
                            + " Runnable r = new Runnable() { public void run() { hits += 10; } }; r.run(); } }");
            Object t = w.newInstance();
            w.call(t, "run", 1);
            MixinTestSupport.eq("both anonymous classes ran", 11, w.get(t, "hits"));
            return null;
        });

        System.exit(MixinTestSupport.finish());
    }
}
