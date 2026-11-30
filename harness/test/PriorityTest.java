public class PriorityTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static void run() {
                    System.out.println("body");
                }

                public static String text(String s) {
                    return s;
                }
            }
            """;

    static String mixin(String name, int priority, String tag) {
        return """
                package demo;

                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;
                import org.spongepowered.asm.mixin.injection.Inject;
                import org.spongepowered.asm.mixin.injection.Redirect;
                import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                    @Inject(method = "run", at = @At("HEAD"))
                    private static void head(CallbackInfo ci) {
                        System.out.println("TAG");
                    }
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("TAG", tag);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("priority", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.LateMixin", mixin("LateMixin", 2000, "late"),
                    "demo.EarlyMixin", mixin("EarlyMixin", 500, "early"), "demo.DefaultMixin", mixin("DefaultMixin", 1000, "default")),
                    "demo.Target", "demo.LateMixin", "demo.EarlyMixin", "demo.DefaultMixin");
            String out = MixinTestSupport.captureOut(() -> w.invokeStatic("run"));
            MixinTestSupport.eq("lower priority runs first", "early\ndefault\nlate\nbody\n", out);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
