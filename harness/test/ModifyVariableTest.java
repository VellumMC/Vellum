public class ModifyVariableTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public int sum(int a, int b) {
                    int c = a + b;
                    int d = c * 2;
                    return c + d;
                }

                public String ops(int a, String s) {
                    int x = a * 2;
                    String y = s + x;
                    return y;
                }

                public int loop(int n) {
                    int total = 0;
                    for (int i = 0; i < n; i++) {
                        total += i;
                    }
                    return total;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"), "demo.Target", "demo.TargetMixin");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("head index", () -> {
            var w = weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 1)
                    private static int first(int v) {
                        return v + 10;
                    }
                    """);
            MixinTestSupport.eq("first argument changed", 39, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("head args only ordinal", () -> {
            var w = weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), ordinal = 1, argsOnly = true)
                    private static int second(int v) {
                        return v + 100;
                    }
                    """);
            MixinTestSupport.eq("second argument changed", 309, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("store", () -> {
            var w = weave("""
                    @ModifyVariable(method = "sum", at = @At(value = "STORE", ordinal = 0))
                    private static int afterStore(int v) {
                        return v * 10;
                    }
                    """);
            MixinTestSupport.eq("variable changed after its first store", 90, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("by type", () -> {
            var w = weave("""
                    @ModifyVariable(method = "ops", at = @At("HEAD"), argsOnly = true)
                    private static String text(String v) {
                        return v + "!";
                    }
                    """);
            MixinTestSupport.eq("string argument changed", "q!2", w.call(w.newInstance(), "ops", 1, "q"));
            return null;
        });
        MixinTestSupport.run("instance handler with target arguments", () -> {
            var w = weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int second(int v, int a, int b) {
                        return v + a + b;
                    }
                    """);
            MixinTestSupport.eq("handler sees the target arguments", 1 + (2 + 1 + 2) + 2 * (1 + (2 + 1 + 2)) + (1 + 2 + 1) * 0 + 0 - 0, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("ambiguous variable is an error", () -> {
            boolean failed = false;
            try {
                weave("""
                        @ModifyVariable(method = "sum", at = @At("HEAD"))
                        private static int any(int v) {
                            return v;
                        }
                        """);
            } catch (Exception e) {
                failed = String.valueOf(e).contains("ordinal");
            }
            MixinTestSupport.check("several ints without selection fail", failed);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
