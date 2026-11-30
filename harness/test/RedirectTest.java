public class RedirectTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public int counter;

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String run(String s) {
                    return shout(s) + helper(s);
                }

                String helper(String s) {
                    return s + "!";
                }

                public String useField() {
                    counter = counter + 1;
                    return "c" + counter;
                }

                public Object make() {
                    return new StringBuilder("x");
                }

                public boolean isStr(Object o) {
                    return o instanceof String;
                }

                public String two(String s) {
                    return helper(s) + helper(s + "2");
                }

                public String withArgs(String a, int b) {
                    return helper(a);
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Redirect;

            @Mixin(Target.class)
            public class TargetMixin {
                @Redirect(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private static String fakeShout(String s) {
                    return "<" + s + ">";
                }

                @Redirect(method = "run", at = @At(value = "INVOKE", target = "Ldemo/Target;helper(Ljava/lang/String;)Ljava/lang/String;"))
                private static String fakeHelper(Target self, String s) {
                    return self.getClass().getSimpleName() + s;
                }

                @Redirect(method = "useField", at = @At(value = "FIELD", target = "Ldemo/Target;counter:I", opcode = 180))
                private static int getCounter(Target t) {
                    return 100;
                }

                @Redirect(method = "useField", at = @At(value = "FIELD", target = "Ldemo/Target;counter:I", opcode = 181))
                private static void putCounter(Target t, int v) {
                    t.counter = v + 1000;
                }

                @Redirect(method = "make", at = @At(value = "NEW", target = "java/lang/StringBuilder"))
                private static StringBuilder newBuilder(String s) {
                    return new StringBuilder("redirected:" + s);
                }

                @Redirect(method = "isStr", at = @At(value = "INSTANCEOF", target = "java/lang/String"))
                private static boolean fakeInstance(Object o) {
                    return o != null;
                }

                @Redirect(method = "two", at = @At(value = "INVOKE", target = "Ldemo/Target;helper(Ljava/lang/String;)Ljava/lang/String;", ordinal = 1))
                private static String second(Target t, String s) {
                    return "second:" + s;
                }

                @Redirect(method = "withArgs", at = @At(value = "INVOKE", target = "Ldemo/Target;helper(Ljava/lang/String;)Ljava/lang/String;"))
                private static String extras(Target t, String s, String a, int b) {
                    return s + "/" + a + "/" + b;
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("redirect", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            Object t = w.newInstance();
            MixinTestSupport.eq("static and instance call redirect", "<hi>Targethi", w.call(t, "run", "hi"));
            MixinTestSupport.eq("field get redirect", "c100", w.call(t, "useField"));
            MixinTestSupport.eq("field put redirect", 1101, w.get(t, "counter"));
            MixinTestSupport.eq("new redirect", "redirected:x", String.valueOf(w.call(t, "make")));
            MixinTestSupport.eq("instanceof redirect", true, w.call(t, "isStr", 5));
            MixinTestSupport.eq("ordinal", "a!second:a2", w.call(t, "two", "a"));
            MixinTestSupport.eq("target arguments appended", "q/q/7", w.call(t, "withArgs", "q", 7));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
