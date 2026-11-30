import java.util.LinkedHashMap;
import java.util.Map;

public class RealChainSugarTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                static String shout(String s) {
                    return s.toUpperCase();
                }

                static String join(String s, int b, long c) {
                    return s + ":" + b + ":" + c;
                }

                static void log(String s) {
                    trace += s + ";";
                }

                public String work(int a, String tag) {
                    int k = a * 10;
                    String r = shout(tag + a);
                    log("w" + k);
                    return r;
                }

                public static String callJoin(String s, long w) {
                    int k = s.length() * 7;
                    return join(s, k, w);
                }
            }
            """;

    static String mixin(String name, int priority, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
                import com.llamalad7.mixinextras.sugar.Local;
                import com.llamalad7.mixinextras.sugar.Share;
                import com.llamalad7.mixinextras.sugar.ref.*;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("BODY", body);
    }

    static final String SHOUT = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;";
    static final String JOIN = "Ldemo/Target;join(Ljava/lang/String;IJ)Ljava/lang/String;";

    static MixinTestSupport.Woven weave(String inner, String outer) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("demo.Target", TARGET);
        m.put("demo.Inner", mixin("Inner", 500, inner));
        m.put("demo.Outer", mixin("Outer", 1000, outer));
        return MixinTestSupport.weave(m, "demo.Target", "demo.Inner", "demo.Outer");
    }

    static String link(String tag) {
        return """
                @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                private String w(String s, Operation<String> original, @Local(ordinal = 1) int k) {
                    return original.call(s + "TAG" + k) + "TAG";
                }
                """.formatted(SHOUT).replace("TAG", tag);
    }

    static String take(MixinTestSupport.Woven w) throws Exception {
        String t = (String) w.get(null, "trace");
        w.target.getDeclaredField("trace").set(null, "");
        return t;
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("inner wrapoperation reads a local", () -> {
            var w = weave("""
                    @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String inner(String s, Operation<String> original, @Local(ordinal = 1) int k) {
                        return original.call(s + k);
                    }
                    """.formatted(SHOUT), """
                    @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String outer(String s, Operation<String> original) {
                        return original.call(s + "-") + "!";
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("local reached the inner link", "X5-50!", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        MixinTestSupport.run("inner wrapoperation writes a local ref, outer reads the local", () -> {
            var w = weave("""
                    @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String inner(String s, Operation<String> original, @Local(ordinal = 1) LocalIntRef k) {
                        k.set(k.get() + 1);
                        return original.call(s);
                    }
                    """.formatted(SHOUT), """
                    @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String outer(String s, Operation<String> original, @Local(ordinal = 1) int k) {
                        return original.call(s + k);
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("outer saw the site value", "X550", w.call(w.newInstance(), "work", 5, "x"));
            MixinTestSupport.eq("write from the inner link reached the later code", "w51;", take(w));
            return null;
        });
        MixinTestSupport.run("inner wrapoperation with long and double operands and a share", () -> {
            var w = weave("""
                    @WrapOperation(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private static String inner(String s, int b, long c, Operation<String> original, @Local(ordinal = 0) int k,
                            @Share("seen") LocalRef<String> seen) {
                        seen.set(s + k);
                        return original.call(s, b, c + 1);
                    }
                    """.formatted(JOIN), """
                    @WrapOperation(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private static String outer(String s, int b, long c, Operation<String> original, @Share("seen") LocalRef<String> seen) {
                        String r = original.call(s + "_", b, c * 10);
                        return r + "|" + seen.get();
                    }
                    """.formatted(JOIN));
            MixinTestSupport.eq("inner sees its own local and the shared ref", "ab_:14:31|ab_14", w.invokeStatic("callJoin", "ab", 3L));
            return null;
        });
        MixinTestSupport.run("three links with sugar on the two inner ones", () -> {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("demo.Target", TARGET);
            m.put("demo.A", mixin("A", 100, link("N")));
            m.put("demo.B", mixin("B", 200, link("M")));
            m.put("demo.C", mixin("C", 300, link("L")));
            var w = MixinTestSupport.weave(m, "demo.Target", "demo.A", "demo.B", "demo.C");
            MixinTestSupport.eq("order and locals", "X5L50M50N50NML", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
