public class ModifyArgTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String join(String a, int b, long c) {
                    return a + ":" + b + ":" + c;
                }

                public String callJoin(String x) {
                    return join(x, 5, 9L);
                }

                public String callJoinTwice(String x) {
                    return join(x, 1, 2L) + "|" + join(x, 3, 4L);
                }

                public double scale(double v) {
                    return v * 2.0 + 10;
                }

                public int limit(int v) {
                    if (v > 100) {
                        return 100;
                    }
                    return v + 7;
                }

                public String label() {
                    return "name".toUpperCase();
                }

                public int positive(int v) {
                    if (v > 0) {
                        return 100;
                    }
                    return 200;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Constant;
            import org.spongepowered.asm.mixin.injection.ModifyArg;
            import org.spongepowered.asm.mixin.injection.ModifyArgs;
            import org.spongepowered.asm.mixin.injection.ModifyConstant;
            import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

            @Mixin(Target.class)
            public class TargetMixin {
                @ModifyArg(method = "callJoin", at = @At(value = "INVOKE", target = "Ldemo/Target;join(Ljava/lang/String;IJ)Ljava/lang/String;"), index = 1)
                private static int modInt(int b) {
                    return b * 10;
                }

                @ModifyArg(method = "callJoin", at = @At(value = "INVOKE", target = "Ldemo/Target;join(Ljava/lang/String;IJ)Ljava/lang/String;"))
                private static long modLong(long c) {
                    return c + 1000L;
                }

                @ModifyArgs(method = "callJoinTwice", at = @At(value = "INVOKE", target = "Ldemo/Target;join(Ljava/lang/String;IJ)Ljava/lang/String;", ordinal = 1))
                private static void modAll(Args args) {
                    args.set(0, "two");
                    int b = args.get(1);
                    args.set(1, b + 100);
                }

                @ModifyConstant(method = "scale", constant = @Constant(doubleValue = 2.0))
                private static double factor(double d) {
                    return d + 1.0;
                }

                @ModifyConstant(method = "limit", constant = @Constant(intValue = 100))
                private static int cap(int v) {
                    return 50;
                }

                @ModifyConstant(method = "label", constant = @Constant(stringValue = "name"))
                private static String text(String s) {
                    return s + "-changed";
                }

                @ModifyConstant(method = "positive", constant = @Constant(intValue = 0, expandZeroConditions = Constant.Condition.GREATER_THAN_ZERO))
                private static int zero(int z) {
                    return 5;
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("modify", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            Object t = w.newInstance();
            MixinTestSupport.eq("modifyarg index and type", "a:50:1009", w.call(t, "callJoin", "a"));
            MixinTestSupport.eq("modifyargs second call only", "x:1:2|two:103:4", w.call(t, "callJoinTwice", "x"));
            MixinTestSupport.eq("modifyconstant double", 3.0 * 4 + 10, w.call(t, "scale", 4.0));
            MixinTestSupport.eq("modifyconstant int in branch", 50, w.call(t, "limit", 150));
            MixinTestSupport.eq("modifyconstant string", "NAME-CHANGED", String.valueOf(w.call(t, "label")));
            MixinTestSupport.eq("modifyconstant zero condition", 100, w.call(t, "positive", 7));
            MixinTestSupport.eq("modifyconstant zero condition false", 200, w.call(t, "positive", 3));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
