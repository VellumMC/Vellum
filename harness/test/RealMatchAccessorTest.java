public class RealMatchAccessorTest {
    static final String TARGET = """
            package demo;

            public class Target {
                private final int fixed = 3;
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("final setter without Mutable only warns", () -> {
            String mixin = """
                    package demo;

                    import org.spongepowered.asm.mixin.*;
                    import org.spongepowered.asm.mixin.gen.*;

                    @Mixin(Target.class)
                    public interface M {
                        @Accessor("fixed")
                        int getFixed();

                        @Accessor("fixed")
                        void setFixed(int v);
                    }
                    """;
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.M", mixin), "demo.Target", "demo.M");
            MixinTestSupport.eq("getter works", 3, w.get(w.newInstance(), "fixed"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
