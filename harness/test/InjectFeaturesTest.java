public class InjectFeaturesTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static StringBuilder log = new StringBuilder();

                static {
                    log("clinit");
                }

                public static void log(String s) {
                    log.append(s).append(' ');
                }

                public static String take() {
                    String s = log.toString().trim();
                    log.setLength(0);
                    return s;
                }

                public String name = "none";

                public Target() {
                    log("ctor");
                }

                public Target(String n) {
                    this();
                    name = n;
                    log("ctor2");
                }

                public void act() {
                    log("act");
                }

                public static int calc(int x) {
                    if (x > 10) {
                        return 1;
                    }
                    return x * 2;
                }

                public static long mix(long a, double b, int c) {
                    log("mix");
                    return a + (long) b + c;
                }

                public String instanceMethod(String s) {
                    return s + "!";
                }

                public int locals(int a, String s) {
                    int x = a * 2;
                    String y = s + x;
                    log(y);
                    return x;
                }

                public synchronized int syncd(int v) {
                    log("sync");
                    return v;
                }

                public int tryCatch(int v) {
                    try {
                        if (v < 0) {
                            throw new RuntimeException("neg");
                        }
                        return v;
                    } catch (RuntimeException e) {
                        return -1;
                    } finally {
                        log("fin");
                    }
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
            import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"), "demo.Target", "demo.TargetMixin");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("cancel void", () -> {
            var w = weave("""
                    @Inject(method = "act", at = @At("HEAD"), cancellable = true)
                    private void stop(CallbackInfo ci) {
                        Target.log("stopped");
                        ci.cancel();
                    }
                    """);
            Object t = w.newInstance();
            w.invokeStatic("take");
            w.call(t, "act");
            MixinTestSupport.eq("cancel skips the body", "stopped", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("cancel with value and primitive returns", () -> {
            var w = weave("""
                    @Inject(method = "calc", at = @At("HEAD"), cancellable = true)
                    private static void early(int x, CallbackInfoReturnable<Integer> cir) {
                        if (x == 3) {
                            cir.setReturnValue(99);
                        }
                    }

                    @Inject(method = "calc", at = @At("RETURN"), cancellable = true)
                    private static void late(CallbackInfoReturnable<Integer> cir) {
                        cir.setReturnValue(cir.getReturnValue() + 1);
                    }
                    """);
            MixinTestSupport.eq("head cancel returns the set value and skips return hooks", 99, w.invokeStatic("calc", 3));
            MixinTestSupport.eq("first return path", 11, w.invokeStatic("calc", 5));
            MixinTestSupport.eq("second return path", 2, w.invokeStatic("calc", 50));
            return null;
        });
        MixinTestSupport.run("long and double arguments", () -> {
            var w = weave("""
                    @Inject(method = "mix", at = @At("HEAD"))
                    private static void seen(long a, double b, int c, CallbackInfoReturnable<Long> cir) {
                        Target.log("args " + a + " " + b + " " + c);
                    }
                    """);
            w.invokeStatic("take");
            MixinTestSupport.eq("result untouched", 10L, w.invokeStatic("mix", 5L, 2.5, 3));
            MixinTestSupport.eq("arguments seen", "args 5 2.5 3 mix", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("instance handler", () -> {
            var w = weave("""
                    @Inject(method = "instanceMethod", at = @At("HEAD"))
                    private void onCall(String s, CallbackInfoReturnable<String> cir) {
                        Target.log("inst:" + s);
                    }
                    """);
            Object t = w.newInstance();
            w.invokeStatic("take");
            MixinTestSupport.eq("body result", "a!", w.call(t, "instanceMethod", "a"));
            MixinTestSupport.eq("handler ran", "inst:a", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("locals capture", () -> {
            var w = weave("""
                    @Inject(method = "locals", at = @At(value = "INVOKE", target = "log"), locals = LocalCapture.CAPTURE_FAILHARD)
                    private void cap(int a, String s, CallbackInfoReturnable<Integer> cir, int x, String y) {
                        Target.log("cap:" + a + ":" + s + ":" + x + ":" + y);
                    }
                    """);
            Object t = w.newInstance();
            w.invokeStatic("take");
            w.call(t, "locals", 3, "q");
            MixinTestSupport.eq("captured locals", "cap:3:q:6:q6 q6", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("constructor and static initializer", () -> {
            var w = weave("""
                    @Inject(method = "<init>", at = @At("RETURN"))
                    private void afterCtor(CallbackInfo ci) {
                        Target.log("ctorR");
                    }

                    @Inject(method = "<clinit>", at = @At("RETURN"))
                    private static void afterClinit(CallbackInfo ci) {
                        Target.log("clinitR");
                    }
                    """);
            MixinTestSupport.eq("static initializer", "clinit clinitR", w.invokeStatic("take"));
            w.newInstance();
            MixinTestSupport.eq("no-argument constructor", "ctor ctorR", w.invokeStatic("take"));
            w.newInstance("a");
            MixinTestSupport.eq("only the first constructor is selected by name", "ctor ctorR ctor2", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("try catch finally and synchronized", () -> {
            var w = weave("""
                    @Inject(method = "tryCatch", at = @At("RETURN"))
                    private void ret(CallbackInfoReturnable<Integer> cir) {
                        Target.log("R" + cir.getReturnValue());
                    }

                    @Inject(method = "syncd", at = @At("RETURN"))
                    private void ret2(CallbackInfoReturnable<Integer> cir) {
                        Target.log("S");
                    }
                    """);
            Object t = w.newInstance();
            w.invokeStatic("take");
            MixinTestSupport.eq("normal path", 3, w.call(t, "tryCatch", 3));
            MixinTestSupport.eq("normal log", "fin R3", w.invokeStatic("take"));
            MixinTestSupport.eq("catch path", -1, w.call(t, "tryCatch", -5));
            MixinTestSupport.eq("catch log", "fin R-1", w.invokeStatic("take"));
            MixinTestSupport.eq("synchronized", 4, w.call(t, "syncd", 4));
            MixinTestSupport.eq("synchronized log", "sync S", w.invokeStatic("take"));
            return null;
        });
        MixinTestSupport.run("non cancellable cancel throws", () -> {
            var w = weave("""
                    @Inject(method = "act", at = @At("HEAD"))
                    private void bad(CallbackInfo ci) {
                        ci.cancel();
                    }
                    """);
            boolean threw = false;
            try {
                w.call(w.newInstance(), "act");
            } catch (Exception e) {
                threw = String.valueOf(e).contains("not cancellable");
            }
            MixinTestSupport.check("cancel on a non cancellable injection throws", threw);
            return null;
        });
        MixinTestSupport.run("unmatched required injection fails", () -> {
            boolean failed = false;
            try {
                weave("""
                        @Inject(method = "missing", at = @At("HEAD"), require = 1)
                        private void x(CallbackInfo ci) {
                        }
                        """);
            } catch (Exception e) {
                failed = String.valueOf(e).contains("required");
            }
            MixinTestSupport.check("require = 1 with no target is an error", failed);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
