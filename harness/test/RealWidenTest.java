import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.net.URL;
import java.net.URLClassLoader;

public class RealWidenTest {
    static String base(boolean strict) {
        return """
                package base;

                public class Base {
                    VIS int hp = 7;
                    SEC int secret = 5;
                    public final int cnt = 1;
                    VIS int hidden() {
                        return 40;
                    }
                    public int callHidden() {
                        return hidden() + 2;
                    }
                    public static String trace = "";
                }
                """.replace("SEC", strict ? "private" : "public").replace("VIS", strict ? "protected" : "public").replace("public final int cnt", strict ? "final int cnt" : "public int cnt");
    }

    static String helper(boolean strict) {
        return "package base;\n" + (strict ? "" : "public ") + "class Helper {\n    public static int twice(int x) {\n        return x * 2;\n    }\n}\n"
                .replace("class Helper", "class Helper");
    }

    static final String TARGET = """
            package demo;

            public class Target extends base.Base {
                public int own = 3;
                public String run(base.Base other) {
                    return "run";
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.Shadow;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public abstract class TargetMixin {
                @Shadow public int own;
                @Shadow private int secret;

                @Inject(method = "run", at = @At("HEAD"), cancellable = true)
                private void h(base.Base other, CallbackInfoReturnable<String> cir) {
                    other.cnt = 9;
                    cir.setReturnValue("hp" + other.hp + ":" + other.hidden() + ":" + base.Helper.twice(own) + ":" + other.cnt + ":" + secret);
                }
            }
            """;

    static final class Env {
        final Path loose;
        final Path strict;
        final byte[] target;
        final List<MixinSpec.MixinInfo> infos = new ArrayList<>();

        Env() throws Exception {
            Map<String, String> loose = new LinkedHashMap<>();
            loose.put("base.Base", base(false));
            loose.put("base.Helper", helper(false));
            loose.put("demo.Target", TARGET);
            loose.put("demo.TargetMixin", MIXIN);
            this.loose = MixinTestSupport.compile(loose);
            Map<String, String> strict = new LinkedHashMap<>();
            strict.put("base.Base", base(true));
            strict.put("base.Helper", helper(true));
            strict.put("demo.Target", TARGET);
            this.strict = MixinTestSupport.compile(strict);
            target = Files.readAllBytes(this.strict.resolve("demo/Target.class"));
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(this.loose.resolve("demo/TargetMixin.class")));
            infos.add(info);
        }

        ClassLoader resources() throws Exception {
            return new URLClassLoader(new URL[]{strict.toUri().toURL()}, RealWidenTest.class.getClassLoader());
        }
    }

    static final class Defining extends ClassLoader {
        final Map<String, byte[]> bytes = new HashMap<>();

        Defining(ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(n)) {
                byte[] b = bytes.get(n);
                if (b == null) {
                    return super.loadClass(n, resolve);
                }
                Class<?> c = findLoadedClass(n);
                return c != null ? c : defineClass(n, b, 0, b.length);
            }
        }
    }

    static Defining define(Env env, MemberWidening w) throws Exception {
        byte[] woven = MixinWeaver.weave(env.target, env.infos, env.resources(), System.err);
        Defining d = new Defining(RealWidenTest.class.getClassLoader());
        for (String n : List.of("base/Base", "base/Helper")) {
            byte[] b = Files.readAllBytes(env.strict.resolve(n + ".class"));
            d.bytes.put(n.replace('/', '.'), w == null ? b : w.apply(b, n));
        }
        d.bytes.put("demo.Target", woven);
        return d;
    }

    static Object run(Defining d) throws Exception {
        Class<?> t = d.loadClass("demo.Target");
        Object inst = t.getDeclaredConstructor().newInstance();
        Object base = d.loadClass("base.Base").getDeclaredConstructor().newInstance();
        return t.getMethod("run", d.loadClass("base.Base")).invoke(inst, base);
    }

    public static void main(String[] args) throws Exception {
        Env env = new Env();
        MixinTestSupport.run("without widening the weave fails to link", () -> {
            String err = "";
            try {
                run(define(env, null));
            } catch (Throwable t) {
                Throwable c = t.getCause() != null ? t.getCause() : t;
                err = c.toString();
            }
            MixinTestSupport.check("link error without widening: " + err, err.contains("IllegalAccessError") || err.contains("VerifyError"));
            return null;
        });
        MixinTestSupport.run("collect decides the set", () -> {
            MemberWidening w = new MemberWidening(env.resources());
            w.collect(env.infos.get(0));
            MixinTestSupport.eq("widened classes", List.of("base/Helper"), new ArrayList<>(w.widenedClasses()));
            MixinTestSupport.eq("widened members", List.of("f|cnt|I", "f|hp|I", "f|secret|I", "m|hidden|()I"), new ArrayList<>(w.widenedMembers("base/Base")));
            MixinTestSupport.check("target own member untouched", w.widenedMembers("demo/Target").isEmpty());
                        Defining d = define(env, w);
            MixinTestSupport.eq("woven handler runs with widened members", "hp7:40:6:9:5", run(d));
            Object base = d.loadClass("base.Base").getDeclaredConstructor().newInstance();
            MixinTestSupport.eq("private method still called from its own class", 42, base.getClass().getMethod("callHidden").invoke(base));
            return null;
        });
        MixinTestSupport.run("survey access check", () -> {
            MemberWidening w = new MemberWidening(env.resources());
            byte[] woven = MixinWeaver.weave(env.target, env.infos, env.resources(), System.err);
            var h = w.hierarchy();
            List<String> before = MemberWidening.violations(h, woven, env.target, "demo/Target", null);
            MixinTestSupport.check("violations before widening: " + before, before.size() >= 4);
            w.collect(env.infos.get(0));
            List<String> after = MemberWidening.violations(h, woven, env.target, "demo/Target", w);
            MixinTestSupport.eq("violations after widening", List.of(), after);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
