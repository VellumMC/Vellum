public class SugarRefTest {
    static final String ALL = """
            @Inject(method = "kinds", at = @At(value = "INVOKE", target = "log"))
            private void h(CallbackInfoReturnable<String> cir, @Local LocalIntRef i, @Local LocalLongRef l, @Local LocalFloatRef f,
                    @Local LocalDoubleRef d, @Local LocalBooleanRef z, @Local LocalByteRef b, @Local LocalShortRef sh,
                    @Local LocalCharRef c, @Local LocalRef<String> s) {
                i.set(i.get() + 1);
                l.set(l.get() + 10);
                f.set(f.get() + 0.5f);
                d.set(d.get() * 2);
                z.set(!z.get());
                b.set((byte) (b.get() + 1));
                sh.set((short) (sh.get() + 2));
                c.set((char) (c.get() + 1));
                s.set(s.get() + "!");
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("every ref type writes back", () -> {
            for (boolean debug : new boolean[]{true, false}) {
                var w = SugarKitTest.weave(debug, ALL);
                Object r = w.call(w.newInstance(), "kinds", 1, 2L, 3f, 4.0, true, (byte) 5, (short) 6, 'a', "s");
                MixinTestSupport.eq("all nine refs, debug " + debug, "2,12,3.5,8.0,false,6,8,b,s!", r);
            }
            return null;
        });
        MixinTestSupport.run("ref reads the current value without writing", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) LocalIntRef x) {
                        Target.log("x" + x.get());
                    }
                    """);
            MixinTestSupport.eq("result unchanged", 17, w.call(w.newInstance(), "calc", 3, 4L));
            MixinTestSupport.eq("value read", "x6;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("ref write changes the local for the rest of the method", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) LocalIntRef x) {
                        x.set(100);
                    }
                    """);
            MixinTestSupport.eq("x replaced before the return expression", 100 + 7 + 4, w.call(w.newInstance(), "calc", 3, 4L));
            return null;
        });
        MixinTestSupport.run("ref on a static method argument", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "stat", at = @At("HEAD"))
                    private static void h(CallbackInfoReturnable<Integer> cir, @Local(argsOnly = true) LocalRef<String> t, @Local(argsOnly = true) LocalIntRef a) {
                        t.set(t.get() + "?");
                        a.set(a.get() + 10);
                    }
                    """);
            MixinTestSupport.eq("arguments rewritten", 15, w.invokeStatic("stat", 4, "q"));
            MixinTestSupport.eq("string rewritten", "q?15;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("ref write back happens at every return", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "multi", at = @At("RETURN"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) LocalIntRef k) {
                        Target.log("k" + k.get());
                        k.set(0);
                    }
                    """);
            MixinTestSupport.eq("value unaffected", 22, w.call(w.newInstance(), "multi", 2));
            MixinTestSupport.eq("positive", "pos;k20;", SugarKitTest.take(w));
            MixinTestSupport.eq("negative", -27, w.call(w.newInstance(), "multi", -3));
            MixinTestSupport.eq("negative trace", "neg;k-30;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("two handlers chain through the same local", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) LocalIntRef x) {
                        x.set(x.get() + 1);
                    }
                    """, """
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) LocalIntRef x) {
                        x.set(x.get() * 10);
                    }
                    """);
            MixinTestSupport.eq("second handler sees the first write", 70 + 7 + 4, w.call(w.newInstance(), "calc", 3, 4L));
            return null;
        });
        MixinTestSupport.run("modify variable with a ref to another local", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int h(int v, @Local(index = 1) LocalIntRef a) {
                        a.set(a.get() + 100);
                        return v;
                    }
                    """);
            MixinTestSupport.eq("a rewritten, b kept", 309, w.call(w.newInstance(), "sum", 1, 2));
            return null;
        });
        MixinTestSupport.run("by value and ref in one handler", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void h(CallbackInfoReturnable<Integer> cir, @Local(ordinal = 1) int x, @Local(ordinal = 2) LocalIntRef y) {
                        y.set(y.get() + x);
                    }
                    """);
            MixinTestSupport.eq("y becomes 13", 6 + 13 + 4, w.call(w.newInstance(), "calc", 3, 4L));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
