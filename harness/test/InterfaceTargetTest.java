public class InterfaceTargetTest {
    static final String THING = """
            package demo;

            public interface Thing {
                default int calc(int x) {
                    int y = x + 1;
                    return y * 2;
                }

                default String name(String s) {
                    return s.trim();
                }

                static int twice(int v) {
                    return v * 2;
                }
            }
            """;

    static final String IMPL = """
            package demo;

            public class Impl implements Thing {
            }
            """;

    static final String MIXIN = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyReturnValue;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.ModifyArg;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Thing.class)
            public interface TargetMixin {
                @ModifyVariable(method = "calc", at = @At("STORE"))
                private static int bump(int y) {
                    return y + 100;
                }

                @Inject(method = "name", at = @At("HEAD"), cancellable = true)
                private static void head(String s, CallbackInfoReturnable<String> cir) {
                    if (s.equals("skip")) {
                        cir.setReturnValue("skipped");
                    }
                }

                @ModifyReturnValue(method = "twice", at = @At("RETURN"))
                private static int plus(int v) {
                    return v + 1;
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("injectors on an interface target", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Thing", THING, "demo.Impl", IMPL, "demo.TargetMixin", MIXIN),
                    "demo.Thing", "demo.TargetMixin");
            Object o = java.lang.reflect.Proxy.newProxyInstance(w.loader, new Class<?>[]{w.target},
                    (proxy, method, a) -> java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, a));
            Class<?> impl = w.target;
            MixinTestSupport.eq("ModifyVariable in a default method", 2 * (3 + 1 + 100), impl.getMethod("calc", int.class).invoke(o, 3));
            MixinTestSupport.eq("Inject cancels", "skipped", impl.getMethod("name", String.class).invoke(o, "skip"));
            MixinTestSupport.eq("Inject falls through", "x", impl.getMethod("name", String.class).invoke(o, " x "));
            MixinTestSupport.eq("static interface method", 11, w.target.getMethod("twice", int.class).invoke(null, 5));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
