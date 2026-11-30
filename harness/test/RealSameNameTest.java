public class RealSameNameTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                public void join() {
                    trace += "j";
                }
            }
            """;

    static String mixin(String pkg, String tag) {
        return "package " + pkg + ";\n"
                + "import demo.Target;\n"
                + "import org.spongepowered.asm.mixin.Mixin;\n"
                + "import org.spongepowered.asm.mixin.injection.At;\n"
                + "import org.spongepowered.asm.mixin.injection.Inject;\n"
                + "import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;\n"
                + "@Mixin(Target.class)\n"
                + "public class ClientPacketListenerMixin {\n"
                + "    @Inject(method = \"join\", at = @At(\"RETURN\"))\n"
                + "    private void onGameJoin(CallbackInfo ci) {\n"
                + "        Target.trace += \"" + tag + "\";\n"
                + "    }\n"
                + "}\n";
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("two mixins with the same simple name and handler name both apply", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET,
                    "net.a.ClientPacketListenerMixin", mixin("net.a", "A"),
                    "net.b.ClientPacketListenerMixin", mixin("net.b", "B")), "demo.Target",
                    "net.a.ClientPacketListenerMixin", "net.b.ClientPacketListenerMixin");
            w.call(w.newInstance(), "join");
            MixinTestSupport.eq("both handlers ran", "jAB", w.get(null, "trace"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
