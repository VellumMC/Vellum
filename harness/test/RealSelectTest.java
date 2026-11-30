public class RealSelectTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static StringBuilder log = new StringBuilder();
                static int boot;

                static {
                    boot = 1;
                }

                public static String take() {
                    String s = log.toString().trim();
                    log.setLength(0);
                    return s;
                }

                public static class Box {
                    public final int a;
                    public final int b;

                    public Box(int a) {
                        this(a, 0);
                    }

                    public Box(int a, int b) {
                        this.a = a;
                        this.b = b;
                    }
                }

                public void over(int x) {
                    log.append("over-int ");
                }

                public void over(String x) {
                    log.append("over-string ");
                }

                public void withA() {
                    log.append("withA ");
                }

                public void withB() {
                    log.append("withB ");
                }

                public void other() {
                    log.append("other ");
                }

                public int make() {
                    Box one = new Box(3);
                    Box two = new Box(4, 5);
                    return one.a * 100 + two.a * 10 + two.b;
                }

                public int twice(int x) {
                    return Math.min(10, x + 1) + Math.min(20, x + 2);
                }
            }
            """;

    static final String PLAIN = """
            package demo;

            public class Plain {
                public static class Log {
                    public static StringBuilder sb = new StringBuilder();
                }

                public static int counter = 5;

                public Plain() {
                    Log.sb.append("ctor ");
                }

                public Plain(int x) {
                    this();
                    Log.sb.append("ctor2 ");
                }

                public void a() {
                    Log.sb.append("a ");
                }

                public void b() {
                    Log.sb.append("b ");
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import com.llamalad7.mixinextras.expression.Definition;
            import com.llamalad7.mixinextras.expression.Expression;
            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.Redirect;
            import org.spongepowered.asm.mixin.injection.Slice;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"),
                "demo.Target", "demo.TargetMixin");
    }

    static String Plain_log(MixinTestSupport.Woven w) throws Exception {
        Class<?> log = Class.forName("demo.Plain$Log", true, w.loader);
        return log.getField("sb").get(null).toString();
    }

    static String callAll(MixinTestSupport.Woven w) throws Exception {
        Object t = w.newInstance();
        w.invokeStatic("take");
        w.target.getDeclaredMethod("over", int.class).invoke(t, 1);
        w.target.getDeclaredMethod("over", String.class).invoke(t, "s");
        w.call(t, "withA");
        w.call(t, "withB");
        w.call(t, "other");
        return (String) w.invokeStatic("take");
    }

    static void select(String name, String expected, String method) {
        MixinTestSupport.run(name, () -> {
            var w = weave("""
                    @Inject(method = "%s", at = @At("HEAD"))
                    private void h(CallbackInfo ci) { Target.log.append("H "); }
                    """.formatted(method));
            MixinTestSupport.eq(name, expected, callAll(w));
            return null;
        });
    }

    public static void main(String[] args) throws Exception {
        select("name only selects the first overload", "H over-int over-string withA withB other", "over");
        select("trailing star selects every overload", "H over-int H over-string withA withB other", "over*");
        select("regex name with find semantics", "over-int over-string H withA H withB other", "/^with/");
        select("regex name and regex descriptor", "H over-int over-string withA withB other", "/^over/ desc=/\\\\(I\\\\)/");
        select("regex name and plain descriptor", "over-int H over-string withA withB other", "/^over/ (Ljava/lang/String;)V");
        select("owner prefix is ignored", "over-int H over-string withA withB other", "Ldemo/Target;over(Ljava/lang/String;)V");

        MixinTestSupport.run("star alone selects every instance method and constructor", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Plain", PLAIN, "demo.PlainMixin", """
                    package demo;

                    import org.spongepowered.asm.mixin.Mixin;
                    import org.spongepowered.asm.mixin.injection.At;
                    import org.spongepowered.asm.mixin.injection.Inject;
                    import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

                    @Mixin(Plain.class)
                    public class PlainMixin {
                        @Inject(method = "*", at = @At("HEAD"))
                        private void h(CallbackInfo ci) { Plain.Log.sb.append("H "); }
                    }
                    """), "demo.Plain", "demo.PlainMixin");
            Object p = w.newInstance();
            w.call(p, "a");
            w.call(p, "b");
            MixinTestSupport.eq("every instance method and constructor", "H ctor H a H b ", Plain_log(w));
            return null;
        });

        for (String sel : new String[]{"<init>", "<init>*"}) {
            MixinTestSupport.run("constructor selector " + sel, () -> {
                var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Plain", PLAIN, "demo.PlainMixin", """
                        package demo;

                        import org.spongepowered.asm.mixin.Mixin;
                        import org.spongepowered.asm.mixin.injection.At;
                        import org.spongepowered.asm.mixin.injection.Inject;
                        import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

                        @Mixin(Plain.class)
                        public class PlainMixin {
                            @Inject(method = "%s", at = @At("RETURN"))
                            private void h(CallbackInfo ci) { Plain.Log.sb.append("R "); }
                        }
                        """.formatted(sel)), "demo.Plain", "demo.PlainMixin");
                w.newInstance(1);
                MixinTestSupport.eq(sel, sel.endsWith("*") ? "ctor R ctor2 R " : "ctor R ctor2 ", Plain_log(w));
                return null;
            });
        }

        MixinTestSupport.run("star suffix on the static initializer", () -> {
            var w = weave("""
                    @Inject(method = "<clinit>*", at = @At("TAIL"))
                    private static void h(CallbackInfo ci) { Target.boot = 7; }
                    """);
            MixinTestSupport.eq("clinit", 7, w.get(null, "boot"));
            return null;
        });

        String newBox = "target = \"(II)Ldemo/Target$Box;\"";
        MixinTestSupport.run("Redirect NEW by constructor descriptor", () -> {
            var w = weave("""
                    @Redirect(method = "make", at = @At(value = "NEW", %s))
                    private Target.Box swap(int a, int b) { return new Target.Box(9, 9); }
                    """.formatted(newBox));
            MixinTestSupport.eq("redirected", 3 * 100 + 90 + 9, w.call(w.newInstance(), "make"));
            return null;
        });
        MixinTestSupport.run("WrapOperation NEW by constructor descriptor", () -> {
            var w = weave("""
                    @WrapOperation(method = "make", at = @At(value = "NEW", %s))
                    private Target.Box wrap(int a, int b, Operation<Target.Box> original) { return original.call(a + 1, b + 1); }
                    """.formatted(newBox));
            MixinTestSupport.eq("wrapped", 300 + 50 + 6, w.call(w.newInstance(), "make"));
            return null;
        });
        MixinTestSupport.run("ModifyExpressionValue NEW by dotted class name", () -> {
            var w = weave("""
                    @ModifyExpressionValue(method = "make", at = @At(value = "NEW", target = "demo.Target$Box"))
                    private Target.Box mod(Target.Box b) { return new Target.Box(b.a + 1, b.b); }
                    """);
            MixinTestSupport.eq("modified", 400 + 50 + 5, w.call(w.newInstance(), "make"));
            return null;
        });

        MixinTestSupport.run("Inject at an expression", () -> {
            var w = weave("""
                    @Definition(id = "min", method = "Ljava/lang/Math;min(II)I")
                    @Expression("min(?, ?)")
                    @Inject(method = "twice", at = @At("MIXINEXTRAS:EXPRESSION"), cancellable = true)
                    private void h(int x, CallbackInfoReturnable<Integer> ci) { Target.log.append("E "); }
                    """);
            w.invokeStatic("take");
            w.call(w.newInstance(), "twice", 1);
            MixinTestSupport.eq("both calls", "E E", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("Inject at an expression with ordinal", () -> {
            var w = weave("""
                    @Definition(id = "min", method = "Ljava/lang/Math;min(II)I")
                    @Expression("min(?, ?)")
                    @Inject(method = "twice", at = @At(value = "MIXINEXTRAS:EXPRESSION", ordinal = 1))
                    private void h(int x, CallbackInfoReturnable<Integer> ci) { Target.log.append("E "); }
                    """);
            w.invokeStatic("take");
            w.call(w.newInstance(), "twice", 1);
            MixinTestSupport.eq("one call", "E", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("Inject at an expression with a selector suffix and a slice", () -> {
            var w = weave("""
                    @Definition(id = "min", method = "Ljava/lang/Math;min(II)I")
                    @Expression("min(?, ?)")
                    @Inject(method = "twice", at = @At("MIXINEXTRAS:EXPRESSION:LAST"),
                            slice = @Slice(from = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I", ordinal = 0)))
                    private void h(int x, CallbackInfoReturnable<Integer> ci) { Target.log.append("E "); }
                    """);
            w.invokeStatic("take");
            w.call(w.newInstance(), "twice", 1);
            MixinTestSupport.eq("selector accepted", "E E", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("slice delimiter LAST selector", () -> {
            var w = weave("""
                    @Inject(method = "twice", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"),
                            slice = @Slice(from = @At(value = "INVOKE:LAST", target = "Ljava/lang/Math;min(II)I")))
                    private void h(int x, CallbackInfoReturnable<Integer> ci) { Target.log.append("L "); }
                    """);
            w.invokeStatic("take");
            w.call(w.newInstance(), "twice", 1);
            MixinTestSupport.eq("only the last call", "L", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("slice delimiter default is the first match", () -> {
            var w = weave("""
                    @Inject(method = "twice", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"),
                            slice = @Slice(to = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I")))
                    private void h(int x, CallbackInfoReturnable<Integer> ci) { Target.log.append("F "); }
                    """);
            w.invokeStatic("take");
            w.call(w.newInstance(), "twice", 1);
            MixinTestSupport.eq("only the first call", "F", w.invokeStatic("take"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
