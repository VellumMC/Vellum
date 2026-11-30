public class SugarCancelTest {
    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("modify variable cancels with a value", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int h(int v, @Cancellable CallbackInfoReturnable<Integer> cir) {
                        if (v > 5) {
                            cir.setReturnValue(-1);
                        }
                        return v;
                    }
                    """);
            MixinTestSupport.eq("not cancelled", 9, w.call(w.newInstance(), "sum", 1, 2));
            MixinTestSupport.eq("cancelled", -1, w.call(w.newInstance(), "sum", 1, 6));
            return null;
        });
        MixinTestSupport.run("cancel in a void method skips the rest", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "flow", at = @At(value = "STORE", ordinal = 0))
                    private int h(int k, @Cancellable CallbackInfo ci) {
                        if (k > 5) {
                            ci.cancel();
                        }
                        return k;
                    }
                    """);
            w.call(w.newInstance(), "flow", 1);
            MixinTestSupport.eq("runs fully", "f;g;k3;", SugarKitTest.take(w));
            w.call(w.newInstance(), "flow", 5);
            MixinTestSupport.eq("cancelled before the logs", "", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("cancel with a reference return type", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "kinds", at = @At("HEAD"), argsOnly = true)
                    private String h(String s, @Cancellable CallbackInfoReturnable<String> cir) {
                        if (s.isEmpty()) {
                            cir.setReturnValue("early");
                        }
                        return s;
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("cancelled", "early", w.call(t, "kinds", 1, 2L, 3f, 4.0, true, (byte) 5, (short) 6, 'a', ""));
            MixinTestSupport.eq("passes", "1,2,3.0,4.0,true,5,6,a,x", w.call(t, "kinds", 1, 2L, 3f, 4.0, true, (byte) 5, (short) 6, 'a', "x"));
            return null;
        });
        MixinTestSupport.run("cancel works for every return of a method", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "multi", at = @At("HEAD"), argsOnly = true)
                    private int h(int a, @Cancellable CallbackInfoReturnable<Integer> cir) {
                        if (a == 7) {
                            cir.setReturnValue(700);
                        }
                        return a;
                    }
                    """);
            Object t = w.newInstance();
            MixinTestSupport.eq("cancelled", 700, w.call(t, "multi", 7));
            MixinTestSupport.eq("positive", 22, w.call(t, "multi", 2));
            MixinTestSupport.eq("negative", -27, w.call(t, "multi", -3));
            return null;
        });
        MixinTestSupport.run("cancellable with other sugar", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int h(int v, @Share("s") LocalIntRef s, @Cancellable CallbackInfoReturnable<Integer> cir, @Local(index = 1) int a) {
                        s.set(a);
                        cir.setReturnValue(a * 1000 + v);
                        return v;
                    }

                    @Inject(method = "sum", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("s") LocalIntRef s) {
                        Target.log("s" + s.get());
                    }
                    """);
            MixinTestSupport.eq("returns from the modify variable handler", 1002, w.call(w.newInstance(), "sum", 1, 2));
            MixinTestSupport.eq("later HEAD handler is skipped after the cancel", "", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("cancellable on inject", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "stat", at = @At("HEAD"))
                    private static void h(CallbackInfoReturnable<Integer> cir, @Cancellable CallbackInfoReturnable<Integer> other) {
                        other.setReturnValue(55);
                    }
                    """);
            MixinTestSupport.eq("second callback info cancels", 55, w.invokeStatic("stat", 1, "a"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
