public class RealLoadPointTest {
    static final String TARGET = """
            package demo;

            import java.util.List;

            public class Target {
                public final List<String> items;

                public Target(List<String> list) {
                    this.items = list;
                }

                public String join(String a, String b) {
                    return a + b + a;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import java.util.ArrayList;
            import java.util.List;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;

            @Mixin(Target.class)
            public class TargetMixin {
                @ModifyVariable(method = "<init>(Ljava/util/List;)V", at = @At(value = "LOAD", ordinal = 0), argsOnly = true, ordinal = 0)
                private List<String> modify(List<String> list) {
                    List<String> out = new ArrayList<>(list);
                    out.add("added");
                    return out;
                }

                @ModifyVariable(method = "join", at = @At(value = "LOAD", ordinal = 1), argsOnly = true, ordinal = 0)
                private String second(String a) {
                    return a.toUpperCase();
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("LOAD point matches loads of the modified variable only", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            Object t = w.newInstance(java.util.List.of("x"));
            MixinTestSupport.eq("constructor argument modified after super()", java.util.List.of("x", "added"), w.get(t, "items"));
            MixinTestSupport.eq("second load of the variable", "aBA", w.call(t, "join", "a", "B"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
