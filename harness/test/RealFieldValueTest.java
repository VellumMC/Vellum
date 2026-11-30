public class RealFieldValueTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public int hp = 2;

                public int bump() {
                    int v = hp;
                    hp = v + 1;
                    return hp;
                }
            }
            """;

    static String mixin(String at) {
        return """
                package demo;

                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;

                @Mixin(Target.class)
                public class M {
                    @ModifyExpressionValue(method = "bump", at = @At(value = "FIELD", target = "Ldemo/Target;hp:I"OPCODE))
                    private int mod(int v) {
                        return v * 10;
                    }
                }
                """.replace("OPCODE", at);
    }

    static MixinTestSupport.Woven weave(String opcode) throws Exception {
        return MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.M", mixin(opcode)), "demo.Target", "demo.M");
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("field without opcode modifies reads and leaves the write alone", () -> {
            var w = weave("");
            MixinTestSupport.eq("both reads modified, write untouched", 210, w.call(w.newInstance(), "bump"));
            return null;
        });
        MixinTestSupport.run("field with GETFIELD opcode", () -> {
            var w = weave(", opcode = 180");
            MixinTestSupport.eq("reads modified", 210, w.call(w.newInstance(), "bump"));
            return null;
        });
        MixinTestSupport.run("field with PUTFIELD opcode modifies the stored value", () -> {
            var w = weave(", opcode = 181");
            MixinTestSupport.eq("stored value modified", 30, w.call(w.newInstance(), "bump"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
