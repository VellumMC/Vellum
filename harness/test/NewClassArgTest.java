public class NewClassArgTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public String run() {
                    StringBuilder sb = new StringBuilder("a");
                    StringBuffer bf = new StringBuffer("b");
                    return sb.toString() + bf.toString();
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
            import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;

            @Mixin(Target.class)
            public class TargetMixin {
                @WrapOperation(method = "run", at = @At(value = "NEW", args = "class=java/lang/StringBuilder"))
                private StringBuilder wrap(String s, Operation<StringBuilder> original) {
                    return original.call(s + "!");
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("NEW class argument selects one constructor", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            MixinTestSupport.eq("only the StringBuilder is wrapped", "a!b", w.call(w.newInstance(), "run"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
