public class RealMatchCtorHeadTest {
    public static void main(String[] args) throws Exception {
        ctorHead();
        starConstant();
        System.exit(MixinTestSupport.finish());
    }

    static void ctorHead() {
        String target = """
                package demo;

                public class Target {
                    public static StringBuilder log = new StringBuilder();
                    int a = init("a");
                    int b;

                    static int init(String s) {
                        log.append(s).append(' ');
                        return 1;
                    }

                    public Target(int x) {
                        super();
                        log.append("body ");
                        b = x;
                    }

                    public static String take() {
                        String s = log.toString().trim();
                        log.setLength(0);
                        return s;
                    }
                }
                """;
        for (String enforce : new String[]{"DEFAULT", "POST_DELEGATE", "PRE_BODY"}) {
            MixinTestSupport.run("CTOR_HEAD " + enforce, () -> {
                String mixin = """
                        package demo;

                        import org.spongepowered.asm.mixin.*;
                        import org.spongepowered.asm.mixin.injection.*;
                        import org.spongepowered.asm.mixin.injection.callback.*;

                        @Mixin(Target.class)
                        public class M {
                            @Inject(method = "<init>", at = @At(value = "CTOR_HEAD", args = "enforce=%s"))
                            private void head(CallbackInfo ci) {
                                Target.log.append("inject ");
                            }
                        }
                        """.formatted(enforce);
                var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", target, "demo.M", mixin), "demo.Target", "demo.M");
                w.target.getConstructor(int.class).newInstance(1);
                String log = (String) w.invokeStatic("take");
                MixinTestSupport.eq("order", enforce.equals("POST_DELEGATE") ? "inject a body" : "a inject body", log);
                return null;
            });
        }
    }

    static void starConstant() {
        MixinTestSupport.run("star modify constant reaches the constructor", () -> {
            String target = """
                    package demo;

                    public class Sized {
                        public int size;

                        public Sized() {
                            size = 256;
                        }
                    }
                    """;
            String mixin = """
                    package demo;

                    import org.spongepowered.asm.mixin.*;
                    import org.spongepowered.asm.mixin.injection.*;

                    @Mixin(Sized.class)
                    public class SizedMixin {
                        @ModifyConstant(method = "*", constant = @Constant(intValue = 256))
                        private int bigger(int v) {
                            return v * 2;
                        }
                    }
                    """;
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Sized", target, "demo.SizedMixin", mixin), "demo.Sized", "demo.SizedMixin");
            MixinTestSupport.eq("size", 512, w.get(w.newInstance(), "size"));
            return null;
        });
    }
}
