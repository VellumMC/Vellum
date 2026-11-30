public class SugarShareTest {
    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("share between head and invoke and return", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(5);
                    }

                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"))
                    private void mid(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(n.get() * 2);
                    }

                    @Inject(method = "calc", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        Target.log("n" + n.get());
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("value flows to later handlers", "v6;n10;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("defaults of every ref type", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("i") LocalIntRef i, @Share("l") LocalLongRef l,
                            @Share("f") LocalFloatRef f, @Share("d") LocalDoubleRef d, @Share("z") LocalBooleanRef z,
                            @Share("b") LocalByteRef b, @Share("s") LocalShortRef s, @Share("c") LocalCharRef c, @Share("o") LocalRef<String> o) {
                        Target.log(i.get() + "," + l.get() + "," + f.get() + "," + d.get() + "," + z.get() + "," + b.get() + "," + s.get()
                                + "," + (int) c.get() + "," + o.get());
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("zero values and null", "0,0,0.0,0.0,false,0,0,0,null;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("wide and reference shares", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("l") LocalLongRef l, @Share("o") LocalRef<String> o,
                            @Share("d") LocalDoubleRef d) {
                        l.set(1L << 40);
                        o.set("text");
                        d.set(2.5);
                    }

                    @Inject(method = "calc", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("l") LocalLongRef l, @Share("o") LocalRef<String> o,
                            @Share("d") LocalDoubleRef d) {
                        Target.log(l.get() + "/" + o.get() + "/" + d.get());
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("values kept", "v6;1099511627776/text/2.5;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("namespaces and keys are separate", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("k") LocalIntRef a, @Share(value = "k", namespace = "other") LocalIntRef b,
                            @Share("j") LocalIntRef c) {
                        a.set(1);
                        b.set(2);
                        c.set(3);
                    }
                    """, """
                    @Inject(method = "calc", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("k") LocalIntRef a, @Share(value = "k", namespace = "other") LocalIntRef b,
                            @Share("j") LocalIntRef c) {
                        Target.log(a.get() + "" + b.get() + c.get());
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("three slots across two mixins", "v6;123;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share across kinds sees one slot", () -> {
            var w = SugarKitTest.weave("""
                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int mv(int v, @Share("seen") LocalIntRef seen) {
                        seen.set(v + 40);
                        return v;
                    }

                    @Inject(method = "sum", at = @At("HEAD"), cancellable = true)
                    private void head(int a, int b, CallbackInfoReturnable<Integer> cir, @Share("seen") LocalIntRef seen) {
                        Target.log("head" + seen.get());
                    }

                    @Inject(method = "sum", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("seen") LocalIntRef seen) {
                        Target.log("tail" + seen.get());
                    }
                    """);
            MixinTestSupport.eq("body result", 9, w.call(w.newInstance(), "sum", 1, 2));
            MixinTestSupport.eq("handlers at the same HEAD run in declaration order after the share prologue", "head42;tail42;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("other kind creates the share first", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "sum", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(n.get() + 1);
                    }

                    @ModifyVariable(method = "sum", at = @At("HEAD"), index = 2)
                    private int mv(int v, @Share("n") LocalIntRef n) {
                        n.set(n.get() + 10);
                        return v;
                    }

                    @Inject(method = "sum", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        Target.log("n" + n.get());
                    }
                    """);
            w.call(w.newInstance(), "sum", 1, 2);
            MixinTestSupport.eq("both increments land in one slot", "n11;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share on a static method and a second method", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "stat", at = @At("HEAD"))
                    private static void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(7);
                    }

                    @Inject(method = "stat", at = @At("RETURN"))
                    private static void tail(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        Target.log("s" + n.get());
                    }

                    @Inject(method = "multi", at = @At("RETURN"))
                    private void other(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        Target.log("m" + n.get());
                    }
                    """);
            w.invokeStatic("stat", 1, "a");
            w.call(w.newInstance(), "multi", 1);
            MixinTestSupport.eq("each method has its own slot", "a2;s7;pos;m0;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share is shared by several returns", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "multi", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(4);
                    }

                    @Inject(method = "multi", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        Target.log("n" + n.get());
                    }
                    """);
            w.call(w.newInstance(), "multi", 1);
            w.call(w.newInstance(), "multi", -1);
            MixinTestSupport.eq("both returns read it", "pos;n4;neg;n4;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share in a constructor", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "<init>", at = @At("HEAD"))
                    private void head(CallbackInfo ci, @Share("n") LocalIntRef n) {
                        n.set(9);
                    }

                    @Inject(method = "<init>", at = @At("RETURN"))
                    private void tail(CallbackInfo ci, @Share("n") LocalIntRef n) {
                        Target.log("c" + n.get());
                    }
                    """);
            w.newInstance();
            MixinTestSupport.eq("constructor", "c9;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share does not disturb local capture", () -> {
            var w = SugarKitTest.weave("""
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(1);
                    }

                    @Inject(method = "calc", at = @At(value = "INVOKE", target = "log"),
                            locals = org.spongepowered.asm.mixin.injection.callback.LocalCapture.CAPTURE_FAILHARD)
                    private void cap(CallbackInfoReturnable<Integer> cir, int x, double d, String s, int y, @Share("n") LocalIntRef n,
                            @Local(ordinal = 1) int again) {
                        Target.log(x + "/" + d + "/" + s + "/" + y + "/" + n.get() + "/" + again);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("locals list ignores the share slot", "6/4.5/v6/7/1/6;v6;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("share without debug info", () -> {
            var w = SugarKitTest.weave(false, """
                    @Inject(method = "calc", at = @At("HEAD"))
                    private void head(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n) {
                        n.set(8);
                    }

                    @Inject(method = "calc", at = @At("RETURN"))
                    private void tail(CallbackInfoReturnable<Integer> cir, @Share("n") LocalIntRef n, @Local(ordinal = 1) int x) {
                        Target.log("n" + n.get() + "x" + x);
                    }
                    """);
            w.call(w.newInstance(), "calc", 3, 4L);
            MixinTestSupport.eq("works without a local variable table", "v6;n8x6;", SugarKitTest.take(w));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
