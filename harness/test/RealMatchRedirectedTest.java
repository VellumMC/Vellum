public class RealMatchRedirectedTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String run(String s) {
                    return shout(s) + "!";
                }
            }
            """;

    static final String REDIRECT = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Redirect;

            @Mixin(Target.class)
            public class R {
                @Redirect(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private String redirected(String s) {
                    return "r" + s;
                }
            }
            """;

    static final String WRAP = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;

            @Mixin(value = Target.class, priority = 1010)
            public class W {
                @ModifyExpressionValue(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private String modified(String value) {
                    return "<" + value + ">";
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("later injector matches a redirected call", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.R", REDIRECT, "demo.W", WRAP), "demo.Target",
                    "demo.R", "demo.W");
            MixinTestSupport.eq("result", "<rab>!", w.call(w.newInstance(), "run", "ab"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
