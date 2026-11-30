public class SugarLocalTest {
    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("local by ordinal in INVOKE inject", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) int x, @Local(ordinal = 2) int y) {
                        Target.log("x" + x + "y" + y);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("ints captured by ordinal", "x6y7;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("local by type with long and double", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local double d, @Local String s, @Local(argsOnly = true, ordinal = 0) long b) {
                        Target.log(d + "|" + s + "|" + b);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("wide locals", "4.5|v6|4;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("local by index", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(index = 1) int a, @Local(index = 4) int x) {
                        Target.log(a + "/" + x);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("slots 1 and 4", "3/6;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("local by name", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(name = "y") int y, @Local(name = "x") int x) {
                        Target.log(y + "/" + x);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("names", "7/6;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("argsOnly restricts to arguments", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(argsOnly = true) int a) {
                        Target.log("a" + a);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("single int argument", "a3;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("local without debug info by ordinal and index", () -> {
            var w = SugarKitTest.weave(false, """
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 2) int y, @Local(index = 5) double d) {
                        Target.log(y + "/" + d);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("no local names needed", "7/4.5;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("static target and captured value is a copy", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "stat", at = @At(value = "INVOKE", target = "log"))
                    private static void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) int n, @Local(name = "u") String u) {
                        n = 100;
                        Target.log(n + u);
                    }
                    """);
            MixinTestSupport.eq("body result unchanged", 5, w.invokeStatic("stat", 4, "q"));
            MixinTestSupport.eq("handler saw copy", "100q5;q5;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("sugar after target arguments and callback info", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(int a, long b, CallbackInfoReturnable<Integer> cir, @Local(ordinal = 2) int y) {
                        Target.log(a + ":" + b + ":" + y);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("arguments then local", "3:4:7;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("sugar after locals capture parameters", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"),
                            locals = org.spongepowered.asm.mixin.injection.callback.LocalCapture.CAPTURE_FAILHARD)
                    private void h(CallbackInfoReturnable<Integer> cir, int x, double d, String s, int y, @Local(index = 1) int a) {
                        Target.log(x + "/" + d + "/" + s + "/" + y + "/" + a);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("captured locals then sugar", "6/4.5/v6/7/3;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("sugar in each position", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) int first, @Local String middle,
                            @Local(ordinal = 2) int last) {
                        Target.log(first + middle + last);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("first, middle and last sugar", "6v67;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("several injection points and returns", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "multi", at = @At("RETURN"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) int k, @Local(argsOnly = true) int a) {
                        Target.log("r" + k + ":" + a + ":" + cir.getReturnValue());
                    }
                    """);
            w.call(w.newInstance(), "multi", 2);
            w.call(w.newInstance(), "multi", -3);
            MixinTestSupport.eq("both returns", "pos;r20:2:22;neg;r-30:-3:-27;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("void target at several points", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "flow", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfo ci, @Local(ordinal = 1) int k) {
                        Target.log("k" + k);
                    }
                    """);
            w.call(w.newInstance(), "flow", 2);
            MixinTestSupport.eq("every log call", "k6;f;k6;g;k6;k6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("coerce lets a supertype capture a subtype local", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(name = "s") @Coerce CharSequence s) {
                        Target.log("cs" + s.length());
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("string seen as CharSequence", "cs2;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("modify variable with local", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At(value = "STORE", ordinal = 0))
                    private int h(int v, @Local(argsOnly = true, ordinal = 1) int b, @Local(argsOnly = true, ordinal = 0) int a) {
                        return v * 100 + b * 10 + a;
                    }
                    """);
            MixinTestSupport.eq("local captured after the variable", 963, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("modify variable with target arguments and local", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At(value = "STORE", ordinal = 1))
                    private int h(int v, int a, int b, @Local(name = "c") int c) {
                        return v + a * 1000 + b * 100 + c * 10;
                    }
                    """);
            MixinTestSupport.eq("arguments then local", 1239, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
