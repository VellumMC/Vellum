public class SugarWrapTest {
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

                public String work(int a) {
                    int k = a * 10;
                    String r = shout("r" + a);
                    log("w" + k);
                    return r;
                }

                public int pick(int a) {
                    int k = a * 3;
                    if (a > 0) {
                        return a + k;
                    }
                    return k - a;
                }
            }
            """;

    static final String HEAD = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.ModifyReturnValue;
            import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import com.llamalad7.mixinextras.sugar.Local;
            import com.llamalad7.mixinextras.sugar.Share;
            import com.llamalad7.mixinextras.sugar.ref.*;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;

            @Mixin(Target.class)
            public class M {
            """;

    static final String SHOUT = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;";
    static final String LOG = "Ldemo/Target;log(Ljava/lang/String;)V";

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.M", HEAD + body + "}\n"), "demo.Target", "demo.M");
    }

    static String take(MixinTestSupport.Woven w) throws Exception {
        String t = (String) w.get(null, "trace");
        w.target.getDeclaredField("trace").set(null, "");
        return t;
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("local in ModifyExpressionValue", () -> {
            var w = weave("""
                    @ModifyExpressionValue(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String mod(String v, @Local(ordinal = 1) int k) {
                        return v + k;
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("local read", "R330", w.call(w.newInstance(), "work", 3));
            return null;
        });
        MixinTestSupport.run("local ref in WrapOperation writes back", () -> {
            var w = weave("""
                    @WrapOperation(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String wrap(String s, Operation<String> original, @Local(ordinal = 1) LocalIntRef k) {
                        k.set(k.get() + 1);
                        return original.call(s);
                    }
                    """.formatted(SHOUT));
            w.call(w.newInstance(), "work", 3);
            MixinTestSupport.eq("later code sees the write", "w31;", take(w));
            return null;
        });
        MixinTestSupport.run("local in WrapWithCondition", () -> {
            var w = weave("""
                    @WrapWithCondition(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private boolean allow(String s, @Local(ordinal = 1) int k) {
                        return k > 100;
                    }
                    """.formatted(LOG));
            w.call(w.newInstance(), "work", 3);
            MixinTestSupport.eq("blocked by the local", "", take(w));
            w.call(w.newInstance(), "work", 30);
            MixinTestSupport.eq("allowed by the local", "w300;", take(w));
            return null;
        });
        MixinTestSupport.run("local in ModifyReturnValue at several returns", () -> {
            var w = weave("""
                    @ModifyReturnValue(method = "pick", at = @At("RETURN"))
                    private int mod(int v, @Local(ordinal = 1) int k) {
                        return v * 1000 + k;
                    }
                    """);
            MixinTestSupport.eq("first return", 4003, w.call(w.newInstance(), "pick", 1));
            MixinTestSupport.eq("second return", -4006, w.call(w.newInstance(), "pick", -2));
            return null;
        });
        MixinTestSupport.run("share between kinds", () -> {
            var w = weave("""
                    @ModifyExpressionValue(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String mod(String v, @Share("seen") LocalRef<String> seen) {
                        seen.set(v);
                        return v + "!";
                    }

                    @WrapWithCondition(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private boolean allow(String s, @Share("seen") LocalRef<String> seen) {
                        Target.trace += "saw:" + seen.get() + ";";
                        return true;
                    }
                    """.formatted(SHOUT, LOG));
            MixinTestSupport.eq("result", "R2!", w.call(w.newInstance(), "work", 2));
            MixinTestSupport.eq("share crossed kinds", "saw:R2;w20;", take(w));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
