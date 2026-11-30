public class RealSugarKindsTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                static String shout(String s) {
                    return s.toUpperCase();
                }

                static String join(String s, int b, long c) {
                    return s + ":" + b + ":" + c;
                }

                static void log(String s) {
                    trace += s + ";";
                }

                public String work(int a, String tag) {
                    int k = a * 10;
                    String r = shout(tag + a);
                    log("w" + k);
                    return r;
                }

                public String callJoin(String s, long w) {
                    int k = s.length() * 7;
                    return join(s, k, w);
                }

                public int limit(int v, long extra) {
                    int k = (int) extra + 1;
                    if (v > 100) {
                        return 100;
                    }
                    return v + k;
                }
            }
            """;

    static final String HEAD = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import com.llamalad7.mixinextras.sugar.Local;
            import com.llamalad7.mixinextras.sugar.ref.*;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Constant;
            import org.spongepowered.asm.mixin.injection.ModifyArg;
            import org.spongepowered.asm.mixin.injection.ModifyArgs;
            import org.spongepowered.asm.mixin.injection.ModifyConstant;
            import org.spongepowered.asm.mixin.injection.Redirect;
            import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

            @Mixin(Target.class)
            public class M {
            """;

    static final String SHOUT = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;";
    static final String LOG = "Ldemo/Target;log(Ljava/lang/String;)V";
    static final String JOIN = "Ldemo/Target;join(Ljava/lang/String;IJ)Ljava/lang/String;";

    static MixinTestSupport.Woven weave(String body) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.M", HEAD + body + "}\n"), "demo.Target", "demo.M");
    }

    static String take(MixinTestSupport.Woven w) throws Exception {
        String t = (String) w.get(null, "trace");
        w.target.getDeclaredField("trace").set(null, "");
        return t;
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("redirect with a local", () -> {
            var w = weave("""
                    @Redirect(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String redir(String s, @Local(ordinal = 1) int k) {
                        return s + "/" + k;
                    }
                    """.formatted(SHOUT));
            MixinTestSupport.eq("local value reaches the handler", "x5/50", w.call(w.newInstance(), "work", 5, "x"));
            return null;
        });
        MixinTestSupport.run("redirect with a local ref writes back", () -> {
            var w = weave("""
                    @Redirect(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private static String redir(String s, @Local(ordinal = 1) LocalIntRef k) {
                        k.set(k.get() + 1);
                        return s;
                    }
                    """.formatted(SHOUT));
            w.call(w.newInstance(), "work", 5, "x");
            MixinTestSupport.eq("later code sees the write", "w51;", take(w));
            return null;
        });
        MixinTestSupport.run("redirect with a long operand and a local", () -> {
            var w = weave("""
                    @Redirect(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private String redir(String s, int b, long c, @Local(ordinal = 0) int k) {
                        return s + b + "|" + c + "|" + k;
                    }
                    """.formatted(JOIN));
            MixinTestSupport.eq("wide operands survive the spill", "abc21|99|21", w.call(w.newInstance(), "callJoin", "abc", 99L));
            return null;
        });
        MixinTestSupport.run("redirect takes a prefix of the target arguments", () -> {
            var w = weave("""
                    @Redirect(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String one(String s, int a) {
                        return s + "@" + a;
                    }

                    @Redirect(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private String wide(String s, int b, long c, String own) {
                        return own + b + c;
                    }
                    """.formatted(SHOUT, JOIN));
            MixinTestSupport.eq("first target argument", "x7@7", w.call(w.newInstance(), "work", 7, "x"));
            MixinTestSupport.eq("first of two target arguments", "abc213", w.call(w.newInstance(), "callJoin", "abc", 3L));
            return null;
        });
        MixinTestSupport.run("redirect with more plain parameters than the target has is an error", () -> {
            boolean failed = false;
            try {
                weave("""
                        @Redirect(method = "work", at = @At(value = "INVOKE", target = "%s"))
                        private String redir(String s, int a, String tag, int extra) {
                            return s;
                        }
                        """.formatted(SHOUT));
            } catch (Exception e) {
                failed = String.valueOf(e.getMessage()).contains("without @Local or @Share");
            }
            MixinTestSupport.check("readable error", failed);
            return null;
        });
        MixinTestSupport.run("modifyarg with a local and with target arguments", () -> {
            var w = weave("""
                    @ModifyArg(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String withLocal(String s, @Local(ordinal = 1) int k) {
                        return s + "#" + k;
                    }

                    @ModifyArg(method = "callJoin", at = @At(value = "INVOKE", target = "%s"), index = 1)
                    private static int withTarget(int b, String s, long w) {
                        return b + s.length() + (int) w;
                    }
                    """.formatted(LOG, JOIN));
            w.call(w.newInstance(), "work", 3, "x");
            MixinTestSupport.eq("local in modifyarg", "w30#30;", take(w));
            MixinTestSupport.eq("all target arguments", "abc:" + (21 + 3 + 5) + ":5", w.call(w.newInstance(), "callJoin", "abc", 5L));
            return null;
        });
        MixinTestSupport.run("modifyarg with a plain prefix and a local ref", () -> {
            var w = weave("""
                    @ModifyArg(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private String m(String s, int a, @Local(ordinal = 1) LocalIntRef k) {
                        k.set(a);
                        return s + a;
                    }
                    """.formatted(LOG));
            w.call(w.newInstance(), "work", 4, "x");
            MixinTestSupport.eq("prefix then ref", "w40" + "4;", take(w));
            return null;
        });
        MixinTestSupport.run("modifyargs with a local and a prefix", () -> {
            var w = weave("""
                    @ModifyArgs(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private void m(Args args, String s, @Local(ordinal = 0) int k) {
                        args.set(0, s + "-" + k);
                    }
                    """.formatted(JOIN));
            MixinTestSupport.eq("args edited from a local", "ab-14:14:2", w.call(w.newInstance(), "callJoin", "ab", 2L));
            return null;
        });
        MixinTestSupport.run("modifyconstant with a local", () -> {
            var w = weave("""
                    @ModifyConstant(method = "limit", constant = @Constant(intValue = 100))
                    private int cap(int c, @Local(ordinal = 1) int k) {
                        return k;
                    }
                    """);
            MixinTestSupport.eq("constant replaced by the local", 8, w.call(w.newInstance(), "limit", 150, 7L));
            return null;
        });
        MixinTestSupport.run("generic handlers are cast back to the site type", () -> {
            var w = weave("""
                    @ModifyExpressionValue(method = "work", at = @At(value = "INVOKE", target = "%s"))
                    private <T> T mod(T v) {
                        return v;
                    }

                    @Redirect(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private <T> T redir(String s, int b, long c) {
                        return (T) (s + b);
                    }
                    """.formatted(SHOUT, JOIN));
            MixinTestSupport.eq("expression value", "X1", w.call(w.newInstance(), "work", 1, "x"));
            MixinTestSupport.eq("redirect value", "ab14", w.call(w.newInstance(), "callJoin", "ab", 1L));
            return null;
        });
        MixinTestSupport.run("wrapoperation with plain target arguments", () -> {
            var w = weave("""
                    @WrapOperation(method = "callJoin", at = @At(value = "INVOKE", target = "%s"))
                    private String wrap(String s, int b, long c, Operation<String> original, String own) {
                        return original.call(s + own, b, c);
                    }
                    """.formatted(JOIN));
            MixinTestSupport.eq("prefix after the operation", "abab:14:9", w.call(w.newInstance(), "callJoin", "ab", 9L));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
