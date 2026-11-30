import java.util.Map;

public class InjectBasicTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static void hello() {
                    System.out.println("hello body");
                }

                public static String name() {
                    return "original";
                }

                public int twice(int x) {
                    return x * 2;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class TargetMixin {
                @Inject(method = "hello", at = @At("HEAD"))
                private static void head(CallbackInfo ci) {
                    System.out.println("head");
                }

                @Inject(method = "hello", at = @At("RETURN"))
                private static void tail(CallbackInfo ci) {
                    System.out.println("tail");
                }

                @Inject(method = "name", at = @At("RETURN"), cancellable = true)
                private static void rename(CallbackInfoReturnable<String> cir) {
                    cir.setReturnValue(cir.getReturnValue() + "+mixin");
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("head and return", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            String out = MixinTestSupport.captureOut(() -> w.invokeStatic("hello"));
            MixinTestSupport.eq("hello output order", "head\nhello body\ntail\n", out);
            MixinTestSupport.eq("return value rewritten", "original+mixin", w.invokeStatic("name"));
            MixinTestSupport.eq("untouched method", 8, w.call(w.newInstance(), "twice", 4));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
