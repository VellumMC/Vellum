public class MixinExtrasTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public StringBuilder log = new StringBuilder();

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String viaWrap(String s) {
                    return shout(s) + "!";
                }

                public String viaModExpr(String s) {
                    return shout(s).trim();
                }

                public int returnTwice(int x) {
                    return x * 2;
                }

                void act(String s) {
                    log.append(s);
                }

                public void doAct(String s) {
                    act(s);
                    act(s + s);
                }

                public String wrapped(String a, int b) {
                    return a + b;
                }

                public static int staticWrapped(int x) {
                    return x + 1;
                }

                public int branchy(int x) {
                    if (x > 5) {
                        return x * 3;
                    }
                    return x - 3;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.ModifyReturnValue;
            import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
            import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;

            @Mixin(Target.class)
            public class TargetMixin {
                @WrapOperation(method = "viaWrap", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private static String wrapShout(String s, Operation<String> original) {
                    return original.call(s + "?") + "<wrapped>";
                }

                @ModifyExpressionValue(method = "viaModExpr", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private static String modShout(String v) {
                    return v + "-mod";
                }

                @ModifyReturnValue(method = "returnTwice", at = @At("RETURN"))
                private static int plus(int v) {
                    return v + 1000;
                }

                @WrapWithCondition(method = "doAct", at = @At(value = "INVOKE", target = "Ldemo/Target;act(Ljava/lang/String;)V"))
                private static boolean allow(Target t, String s) {
                    return !s.equals("aa");
                }

                @WrapMethod(method = "wrapped")
                private String wrapAll(String a, int b, Operation<String> original) {
                    return "[" + original.call(a, b) + "]";
                }

                @WrapMethod(method = "staticWrapped")
                private static int wrapStatic(int x, Operation<Integer> original) {
                    int r = original.call(x);
                    return r * 10;
                }

                @ModifyReturnValue(method = "branchy", at = @At("RETURN"))
                private static int branchPlus(int v) {
                    return v + 1;
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("mixinextras", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            Object t = w.newInstance();
            MixinTestSupport.eq("wrapoperation", "HI?<wrapped>!", w.call(t, "viaWrap", "hi"));
            MixinTestSupport.eq("modifyexpressionvalue", "HI-mod", w.call(t, "viaModExpr", "hi"));
            MixinTestSupport.eq("modifyreturnvalue", 1006, w.call(t, "returnTwice", 3));
            w.call(t, "doAct", "a");
            MixinTestSupport.eq("wrapwithcondition", "a", String.valueOf(w.get(t, "log")));
            MixinTestSupport.eq("wrapmethod instance", "[x5]", w.call(t, "wrapped", "x", 5));
            MixinTestSupport.eq("wrapmethod static", 50, w.invokeStatic("staticWrapped", 4));
            MixinTestSupport.eq("modifyreturnvalue first return", 19, w.call(t, "branchy", 6));
            MixinTestSupport.eq("modifyreturnvalue second return", 3, w.call(t, "branchy", 5));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
