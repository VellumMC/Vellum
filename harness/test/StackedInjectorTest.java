import java.util.Map;

public class StackedInjectorTest {
    static final String TARGET = """
            package demo;

            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Predicate;

            public class Target implements java.util.function.Consumer<String> {
                public static String seen = "";

                public void accept(String value) {
                }

                static List<String> make() {
                    return new ArrayList<>(List.of("vanilla"));
                }

                public String build() {
                    List<String> list = make();
                    list.add("end");
                    return list.toString();
                }

                public boolean isText(Object o) {
                    return o instanceof String;
                }

                String join(String word, int volume, double pitch) {
                    return word + ":" + volume + ":" + pitch;
                }

                public String say(int times) {
                    return join("hey", 3, 2.0);
                }

                boolean small(int x) {
                    return x < 10;
                }

                public long count(int[] values) {
                    Predicate<Integer> test = this::small;
                    return java.util.Arrays.stream(values).filter(v -> test.test(v)).count();
                }

                boolean allowed(long pos) {
                    return pos % 2 == 0;
                }

                public int tick(int n) {
                    int ticked = 0;
                    for (int i = 0; i < n; i++) {
                        if (allowed(i)) {
                            ticked++;
                        }
                    }
                    return ticked;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Predicate;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Constant;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.ModifyArg;
            import org.spongepowered.asm.mixin.injection.ModifyConstant;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;
            import org.spongepowered.asm.mixin.injection.Redirect;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.ModifyReceiver;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import com.llamalad7.mixinextras.expression.Definition;
            import com.llamalad7.mixinextras.expression.Expression;
            import com.llamalad7.mixinextras.sugar.Share;
            import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;

            """;

    static MixinTestSupport.Woven weave(Map<String, String> mixins) throws Exception {
        var sources = new java.util.LinkedHashMap<String, String>();
        sources.put("demo.Target", TARGET);
        mixins.forEach((name, body) -> sources.put(name, HEADER + "@Mixin(Target.class)\npublic class " + name.substring(5) + " {\n" + body + "}\n"));
        return InjectKitTest.weave(sources, "demo.Target", mixins.keySet().toArray(String[]::new));
    }

    public static void main(String[] args) {
        MixinTestSupport.run("variable after a redirected call", () -> {
            var w = weave(Map.of("demo.A", """
                    @ModifyVariable(method = "build", at = @At(value = "INVOKE_ASSIGN", target = "Ldemo/Target;make()Ljava/util/List;"))
                    private static List<String> mark(List<String> list) {
                        list.add("marked");
                        return list;
                    }

                    @Redirect(method = "build", at = @At(value = "INVOKE", target = "Ldemo/Target;make()Ljava/util/List;"))
                    private static List<String> swap() {
                        return new ArrayList<>(List.of("swapped"));
                    }
                    """));
            MixinTestSupport.eq("both apply", "[swapped, marked, end]", w.call(w.newInstance(), "build"));
            return null;
        });
        MixinTestSupport.run("argument handler that takes the whole call", () -> {
            var w = weave(Map.of("demo.A", """
                    @ModifyArg(method = "say", index = 1,
                            at = @At(value = "INVOKE", target = "Ldemo/Target;join(Ljava/lang/String;ID)Ljava/lang/String;"))
                    private int louder(String word, int volume, double pitch) {
                        return word.length() + volume + (int) pitch;
                    }

                    @ModifyArg(method = "say",
                            at = @At(value = "INVOKE", target = "Ldemo/Target;join(Ljava/lang/String;ID)Ljava/lang/String;"))
                    private double higher(String word, int volume, double pitch, int times) {
                        return pitch * times;
                    }
                    """));
            MixinTestSupport.eq("each sees every argument", "hey:8:6.0", w.call(w.newInstance(), "say", 3));
            return null;
        });
        MixinTestSupport.run("a wildcard leaves bridge methods alone", () -> {
            var w = weave(Map.of("demo.A", """
                    @Inject(method = "accept*", at = @At("RETURN"))
                    private void seen(String value, CallbackInfo ci) {
                        Target.seen += value;
                    }
                    """));
            Object t = w.newInstance();
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<Object> sink = (java.util.function.Consumer<Object>) t;
            sink.accept("a");
            MixinTestSupport.eq("the handler runs once", "a", w.get(null, "seen"));
            return null;
        });
        MixinTestSupport.run("a changed receiver", () -> {
            var w = weave(Map.of("demo.A", """
                    @ModifyReceiver(method = "build", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
                    private List<String> elsewhere(List<String> list, Object added) {
                        Target.seen = "kept " + added + " from " + list;
                        return new ArrayList<>();
                    }
                    """));
            MixinTestSupport.eq("the call goes to the new receiver", "[vanilla]", w.call(w.newInstance(), "build"));
            MixinTestSupport.eq("the handler saw the call", "kept end from [vanilla]", w.get(null, "seen"));
            return null;
        });
        MixinTestSupport.run("an injector Vellum does not know is reported", () -> {
            var err = System.err;
            var captured = new java.io.ByteArrayOutputStream();
            System.setErr(new java.io.PrintStream(captured, true));
            try {
                var sources = new java.util.LinkedHashMap<String, String>();
                sources.put("demo.Target", TARGET);
                sources.put("demo.Custom", "package demo; public @interface Custom { String method(); }");
                sources.put("demo.A", HEADER + "@Mixin(Target.class)\npublic class A { @Custom(method = \"build\") private void later() { } }\n");
                InjectKitTest.weave(sources, "demo.Target", "demo.A");
            } finally {
                System.setErr(err);
            }
            MixinTestSupport.check("the log names the mixin and the annotation",
                    captured.toString().contains("A#later uses demo.Custom, which Vellum does not support yet"));
            return null;
        });
        MixinTestSupport.run("instanceof through ModifyConstant", () -> {
            var w = weave(Map.of("demo.A", """
                    @ModifyConstant(method = "isText", constant = @Constant(classValue = String.class, ordinal = 0))
                    private static boolean check(Object obj, Class<?> type) {
                        return obj instanceof Integer && type == String.class;
                    }
                    """));
            Object t = w.newInstance();
            MixinTestSupport.eq("the handler decides", "true false", w.call(t, "isText", Integer.valueOf(1)) + " " + w.call(t, "isText", "x"));
            return null;
        });
        MixinTestSupport.run("method reference expression", () -> {
            var w = weave(Map.of("demo.A", """
                    @Definition(id = "small", method = "Ldemo/Target;small(I)Z")
                    @Expression("this::small")
                    @ModifyExpressionValue(method = "count", at = @At("MIXINEXTRAS:EXPRESSION"))
                    private Predicate<Integer> narrow(Predicate<Integer> original) {
                        return original.and(v -> v > 2);
                    }
                    """));
            MixinTestSupport.eq("the predicate is replaced", 2L, w.call(w.newInstance(), "count", new int[]{1, 3, 4, 40}));
            return null;
        });
        MixinTestSupport.run("shared value with a redirect and a wrap on one call", () -> {
            var w = weave(Map.of("demo.A", """
                    @Inject(method = "tick", at = @At("HEAD"))
                    private void start(CallbackInfoReturnable<Integer> cir, @Share("pos") LocalLongRef pos) {
                        pos.set(100L);
                    }

                    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Ldemo/Target;allowed(J)Z"))
                    private boolean quick(Target self, long i, @Share("pos") LocalLongRef pos) {
                        return pos.get() == 100L && i < 3;
                    }
                    """, "demo.B", """
                    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Ldemo/Target;allowed(J)Z"))
                    private boolean guard(Target self, long i, Operation<Boolean> original) {
                        return i != 1 && original.call(self, i);
                    }
                    """));
            MixinTestSupport.eq("redirect inside wrap", 2, w.call(w.newInstance(), "tick", 5));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
