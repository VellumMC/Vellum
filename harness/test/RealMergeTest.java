public class RealMergeTest {
    static final String TARGET = """
            package demo;

            public class Target {
                private static final String LABEL = "target";
                protected String title() {
                    return "vanilla";
                }

                public String show() {
                    return title() + ":" + LABEL;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;

            @Mixin(Target.class)
            public abstract class TargetMixin {
                private static final String LABEL = "mixin";

                public String title() {
                    return "modded";
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("unannotated conflicting field and method", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target",
                    "demo.TargetMixin");
            MixinTestSupport.eq("method replaced, target field kept", "modded:target", w.call(w.newInstance(), "show"));
            return null;
        });
        MixinTestSupport.run("same mixin registered twice", () -> {
            var reg = new MixinWeaver.Registry();
            byte[] bytes = java.nio.file.Files.readAllBytes(MixinTestSupport.compile(
                    MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN)).resolve("demo/TargetMixin.class"));
            var quiet = new java.io.PrintStream(java.io.OutputStream.nullOutputStream());
            MixinWeaver.register(reg, "m", bytes, quiet);
            MixinWeaver.register(reg, "m", bytes, quiet);
            MixinTestSupport.eq("one entry", 1, reg.byTarget.get("demo/Target").size());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
