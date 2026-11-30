public class SugarErrorTest {
    static void fails(String name, String body, String... fragments) {
        MixinTestSupport.run(name, () -> {
            String err = SugarKitTest.error(() -> SugarKitTest.weave(body));
            boolean ok = err != null && err.startsWith("MixinError");
            for (String f : fragments) {
                ok &= err != null && err.contains(f);
            }
            if (!ok) {
                System.out.println("  error was: " + err);
            }
            MixinTestSupport.check(name, ok);
            return null;
        });
    }

    static String inject(String params) {
        return "@Inject(method = \"calc\", at = @At(value = \"INVOKE\", target = \"log\"))\n"
                + "private void h(CallbackInfoReturnable<Integer> cir, " + params + ") {\n}\n";
    }

    public static void main(String[] args) throws Exception {
        fails("ambiguous type", inject("@Local int x"), "sugar parameter 1", "variables of type int", "ordinal, index or name");
        fails("no variable of the type", inject("@Local Thread t"), "no variable of type Thread");
        fails("ordinal too large", inject("@Local(ordinal = 9) int x"), "ordinal 9", "only 3 variable(s)");
        fails("unknown name", inject("@Local(name = \"nope\") int x"), "no variable named [nope]");
        fails("index without a variable", inject("@Local(index = 40) int x"), "no variable in slot 40");
        fails("index of another type", inject("@Local(index = 1) String x"), "slot 1", "int", "String");
        fails("arguments only finds none", inject("@Local(argsOnly = true) String x"), "no variable of type String");
        fails("non sugar after sugar", inject("@Local(ordinal = 1) int x, int plain"), "sugar parameter 2", "must be last");
        fails("share needs a ref type", inject("@Share(\"k\") int x"), "@Share", "LocalRef");
        fails("share needs a key", inject("@Share(\"\") LocalIntRef x"), "empty @Share key");
        fails("coerce alone", inject("@Coerce Object x"), "@Coerce without @Local");
        fails("two sugar annotations", inject("@Local(ordinal = 1) @Share(\"k\") LocalIntRef x"), "more than one");
        fails("raw local ref", inject("@Local(ordinal = 1) LocalRef x"), "raw LocalRef");
        fails("cancellable of the wrong type", inject("@Cancellable CallbackInfo ci"), "must be CallbackInfoReturnable", "returns a value");
        fails("cancellable on a void method",
                "@Inject(method = \"flow\", at = @At(\"HEAD\"))\nprivate void h(CallbackInfo ci, @Cancellable CallbackInfoReturnable<Integer> c) {\n}\n",
                "must be CallbackInfo", "returns void");
        fails("share declared with two types", """
                @Inject(method = "calc", at = @At("HEAD"))
                private void a(CallbackInfoReturnable<Integer> cir, @Share("k") LocalIntRef x) {
                }

                @Inject(method = "calc", at = @At("RETURN"))
                private void b(CallbackInfoReturnable<Integer> cir, @Share("k") LocalLongRef x) {
                }
                """, "@Share 'k'", "LocalLongRef", "LocalIntRef");
        fails("share type differs across kinds", """
                @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                private int a(int v, @Share("k") LocalIntRef x) {
                    return v;
                }

                @Inject(method = "sum", at = @At("RETURN"))
                private void b(CallbackInfoReturnable<Integer> cir, @Share("k") LocalLongRef x) {
                }
                """, "@Share 'k'");
        fails("modify variable reports sugar errors", """
                @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                private int a(int v, @Local(ordinal = 7) int x) {
                    return v;
                }
                """, "TargetMixin#a", "ordinal 7");
        MixinTestSupport.run("names need debug info", () -> {
            String err = SugarKitTest.error(() -> SugarKitTest.weave(false, inject("@Local(name = \"x\") int x")));
            MixinTestSupport.check("name without a local variable table", err != null && err.contains("local variable names"));
            return null;
        });
        MixinTestSupport.run("variables after the point are not in scope", () -> {
            String err = SugarKitTest.error(() -> SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(name = "x") int x) {
                    }
                    """));
            MixinTestSupport.check("x is not assigned at the head", err != null && err.contains("no variable named [x]"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
