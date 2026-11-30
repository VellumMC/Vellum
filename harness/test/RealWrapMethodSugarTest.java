import java.util.LinkedHashMap;
import java.util.Map;

public class RealWrapMethodSugarTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                static String shout(String s) {
                    return s.toUpperCase();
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

                public double calc(long a, double b) {
                    long t = a * 2;
                    double u = b + t;
                    return t + u;
                }
            }
            """;

    static String mixin(String name, int priority, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import com.llamalad7.mixinextras.injector.ModifyReturnValue;
                import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.sugar.Local;
                import com.llamalad7.mixinextras.sugar.Share;
                import com.llamalad7.mixinextras.sugar.ref.*;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;
                import org.spongepowered.asm.mixin.injection.Inject;
                import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("BODY", body);
    }

    static final String SHOUT = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;";

    static MixinTestSupport.Woven weave(Object... nameBodyPriority) throws Exception {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("demo.Target", TARGET);
        String[] names = new String[nameBodyPriority.length / 3];
        for (int i = 0; i < names.length; i++) {
            names[i] = "demo." + nameBodyPriority[i * 3];
            m.put(names[i], mixin((String) nameBodyPriority[i * 3], (Integer) nameBodyPriority[i * 3 + 1], (String) nameBodyPriority[i * 3 + 2]));
        }
        return MixinTestSupport.weave(m, "demo.Target", names);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("wrapmethod with a local argument and a share set inside the body", () -> {
            var w = weave("M", 1000, """
                    @ModifyExpressionValue(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String mod(String v, @Share("seen") LocalRef<String> seen) {
                        seen.set(v);
                        return v;
                    }

                    @WrapMethod(method = "work")
                    private String wrap(int a, String tag, Operation<String> original, @Share("seen") LocalRef<String> seen,
                            @Local(ordinal = 0) int again) {
                        String r = original.call(a, tag);
                        return r + "|" + seen.get() + "|" + again;
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("share crossed the wrapped body", "X5|X5|5", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        MixinTestSupport.run("wrapmethod share with wide parameters and renumbered locals", () -> {
            var w = weave("M", 1000, """
                    @ModifyReturnValue(method = "calc", at = @At("RETURN"))
                    private double ret(double v, @Share("sum") LocalDoubleRef sum) {
                        sum.set(v);
                        return v;
                    }

                    @WrapMethod(method = "calc")
                    private double wrap(long a, double b, Operation<Double> original, @Share("sum") LocalDoubleRef sum) {
                        double r = original.call(a, b);
                        return r + sum.get();
                    }
                    """);
            MixinTestSupport.eq("sum read after the body", 25.0, w.call(w.newInstance(), "calc", 3L, 0.5));
            return null;
        });
        MixinTestSupport.run("injectors see the body of a wrapped method", () -> {
            var w = weave("M", 1000, """
                    @Inject(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private void before(int a, String tag, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<String> cir,
                            @Share("order") LocalRef<String> order) {
                        order.set("inject");
                    }

                    @WrapMethod(method = "work")
                    private String wrap(int a, String tag, Operation<String> original, @Share("order") LocalRef<String> order) {
                        order.set("wrap");
                        String r = original.call(a, tag);
                        return r + order.get();
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("the inject ran inside the wrap", "X5inject", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        MixinTestSupport.run("chained wrapmethod with sugar on the inner handler", () -> {
            var w = weave("Inner", 500, """
                    @WrapMethod(method = "work")
                    private String wrap(int a, String tag, Operation<String> original, @Local(ordinal = 0) int again) {
                        return original.call(a + 1, tag) + again;
                    }
                    """, "Outer", 1000, """
                    @WrapMethod(method = "work")
                    private String wrap(int a, String tag, Operation<String> original) {
                        return original.call(a * 2, tag) + "!";
                    }
                    """);
            MixinTestSupport.eq("inner local came from the wrapper", "X115!", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
