public class RealOrderTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String run(String s) {
                    return shout(s) + "!";
                }

                public int value() {
                    return Integer.parseInt("4") + 1;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.Redirect;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static String run(String body) throws Exception {
        var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"),
                "demo.Target", "demo.TargetMixin");
        return (String) w.call(w.newInstance(), "run", "x");
    }

    public static void main(String[] args) throws Exception {
        String shout = "target = \"Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;\"";
        MixinTestSupport.run("inject at a call that a later WrapOperation wraps", () -> {
            String r = run("""
                    @WrapOperation(method = "run", at = @At(value = "INVOKE", %s))
                    private static String wrap(String s, Operation<String> original) {
                        return original.call(s) + "<w>";
                    }

                    @Inject(method = "run", at = @At(value = "INVOKE", %s), cancellable = true)
                    private static void before(String s, CallbackInfoReturnable<String> ci) {
                        ci.setReturnValue("cancelled");
                    }
                    """.formatted(shout, shout));
            MixinTestSupport.eq("inject still found", "cancelled", r);
            return null;
        });
        MixinTestSupport.run("inject at a call that a ModifyExpressionValue changes", () -> {
            String r = run("""
                    @ModifyExpressionValue(method = "run", at = @At(value = "INVOKE", %s))
                    private static String mod(String v) {
                        return v + "<m>";
                    }

                    @Inject(method = "run", at = @At(value = "INVOKE", %s), cancellable = true)
                    private static void before(String s, CallbackInfoReturnable<String> ci) {
                        ci.setReturnValue("cancelled");
                    }
                    """.formatted(shout, shout));
            MixinTestSupport.eq("inject still found", "cancelled", r);
            return null;
        });
        MixinTestSupport.run("inject at a call that a Redirect of the same mixin replaces", () -> {
            String r = run("""
                    @Redirect(method = "run", at = @At(value = "INVOKE", %s))
                    private static String redirect(String s) {
                        return "R" + s;
                    }

                    @Inject(method = "run", at = @At(value = "INVOKE", %s), cancellable = true)
                    private static void before(CallbackInfoReturnable<String> ci) {
                        ci.setReturnValue("cancelled");
                    }
                    """.formatted(shout, shout));
            MixinTestSupport.eq("inject still found", "cancelled", r);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
