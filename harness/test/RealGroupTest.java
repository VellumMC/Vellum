public class RealGroupTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String log = "";

                public void run() {
                    log += "run ";
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Group;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"),
                "demo.Target", "demo.TargetMixin");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("group with one working member passes", () -> {
            var w = weave("""
                    @Group(name = "g", min = 1, max = 1)
                    @Inject(method = "run", at = @At("HEAD"))
                    private void a(CallbackInfo ci) { Target.log += "a "; }

                    @Group(name = "g", min = 1, max = 1)
                    @Inject(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;gone()V"))
                    private void b(CallbackInfo ci) { Target.log += "b "; }
                    """);
            w.call(w.newInstance(), "run");
            MixinTestSupport.eq("only a", "a run ", w.get(null, "log"));
            return null;
        });
        MixinTestSupport.run("group with no working member fails", () -> {
            String err = SugarKitTest.error(() -> weave("""
                    @Group(name = "g", min = 1, max = 1)
                    @Inject(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;gone()V"))
                    private void b(CallbackInfo ci) { }
                    """));
            MixinTestSupport.check("group min", err != null && err.contains("group 'g'"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
