import java.util.Map;

public class LoopPointsTest {
    static final String TARGET = """
            package demo;

            import java.util.ArrayList;
            import java.util.List;

            public class Target {
                public static int calls;

                public static void ran() {
                    if (++calls > 50) {
                        throw new IllegalStateException("the handler runs on every pass of the loop");
                    }
                }

                static List<Integer> make() {
                    return new ArrayList<>();
                }

                public String collect(int n) {
                    List<Integer> list = make();
                    while (list.size() < n) {
                        list.add(list.size());
                    }
                    return list.toString();
                }

                public int countDown(int n) {
                    while (n > 0) {
                        n--;
                    }
                    return n;
                }

                public int sum(int n) {
                    int total = 0;
                    do {
                        total += n--;
                    } while (n > 0);
                    return total;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import java.util.ArrayList;
            import java.util.List;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class A {
            """;

    static final String MAKE = "Ldemo/Target;make()Ljava/util/List;";

    static MixinTestSupport.Woven weave(boolean debug, String body) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put("demo.Target", TARGET);
        sources.put("demo.A", HEADER + body + "}\n");
        return debug ? InjectKitTest.weaveDebug(sources, "demo.Target", "demo.A") : InjectKitTest.weave(sources, "demo.Target", "demo.A");
    }

    static void each(String name, String body, String method, Object arg, Object result, int calls) {
        for (boolean debug : new boolean[]{false, true}) {
            String label = name + (debug ? " with variable names" : "");
            MixinTestSupport.run(label, () -> {
                var w = weave(debug, body);
                MixinTestSupport.eq(label + ": result", result, w.call(w.newInstance(), method, arg));
                MixinTestSupport.eq(label + ": handler runs", calls, w.get(null, "calls"));
                return null;
            });
        }
    }

    public static void main(String[] args) {
        each("variable after a call, then a loop", """
                @ModifyVariable(method = "collect", at = @At(value = "INVOKE_ASSIGN", target = "%s"))
                private static List<Integer> seed(List<Integer> list) {
                    Target.ran();
                    return new ArrayList<>(List.of(9));
                }
                """.formatted(MAKE), "collect", 3, "[9, 1, 2]", 1);
        each("injection after a call, then a loop", """
                @Inject(method = "collect", at = @At(value = "INVOKE_ASSIGN", target = "%s"))
                private void seen(CallbackInfoReturnable<String> cir) {
                    Target.ran();
                }
                """.formatted(MAKE), "collect", 3, "[0, 1, 2]", 1);
        each("variable at a store, then a loop", """
                @ModifyVariable(method = "sum", at = @At(value = "STORE", ordinal = 0), index = 2)
                private int start(int total) {
                    Target.ran();
                    return total + 100;
                }
                """, "sum", 3, 106, 1);
        each("injection at the head of a method that opens with a loop", """
                @Inject(method = "countDown", at = @At("HEAD"))
                private void once(CallbackInfoReturnable<Integer> cir) {
                    Target.ran();
                }
                """, "countDown", 3, 0, 1);
        each("variable at the head of a method that opens with a loop", """
                @ModifyVariable(method = "countDown", at = @At("HEAD"), argsOnly = true)
                private int more(int n) {
                    Target.ran();
                    return n + 2;
                }
                """, "countDown", 3, 0, 1);
        System.exit(MixinTestSupport.finish());
    }
}
