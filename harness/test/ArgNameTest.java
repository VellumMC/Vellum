import java.util.Map;

public class ArgNameTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                public String pick(String s) {
                    trace += "p";
                    return s;
                }
            }
            """;

    static final String FIRST = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class A {
                @Inject(method = "pick", at = @At("HEAD"))
                private void seen(String s, CallbackInfoReturnable<String> cir) {
                    Target.trace += "a";
                }
            }
            """;

    static final String SECOND = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;

            @Mixin(Target.class)
            public class B {
                @ModifyVariable(method = "pick", at = @At("HEAD"), argsOnly = true, name = "s")
                private String swap(String s) {
                    return s + "!";
                }
            }
            """;

    public static void main(String[] args) {
        MixinTestSupport.run("an argument is found by name after another mixin injected at the head", () -> {
            Map<String, String> sources = new java.util.LinkedHashMap<>();
            sources.put("demo.Target", TARGET);
            sources.put("demo.A", FIRST);
            sources.put("demo.B", SECOND);
            var w = InjectKitTest.weaveDebug(sources, "demo.Target", "demo.A", "demo.B");
            MixinTestSupport.eq("value", "x!", w.call(w.newInstance(), "pick", "x"));
            MixinTestSupport.eq("trace", "ap", w.get(null, "trace"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
