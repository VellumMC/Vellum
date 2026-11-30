public class RedirectArrayTest {
    static final String TARGET = """
            package demo;

            public class Target {
                private int[] values = {10, 20, 30};
                private String[] names = {"a", "b"};

                public int read(int i) {
                    return values[i] + 1;
                }

                public String readName(int i) {
                    return names[i];
                }

                public void write(int i, int v) {
                    values[i] = v;
                }

                public int size() {
                    return values.length;
                }

                public int sum() {
                    return values[0] + values[1] + values[2];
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
                @Redirect(method = "read", at = @At(value = "FIELD", target = "Ldemo/Target;values:[I", opcode = 180, args = "array=get"))
                private int get(int[] array, int index) {
                    return array[index] * 100;
                }

                @Redirect(method = "readName", at = @At(value = "FIELD", target = "Ldemo/Target;names:[Ljava/lang/String;", opcode = 180, args = "array=get"))
                private static String getName(String[] array, int index) {
                    return array[index] + "!";
                }

                @Redirect(method = "write", at = @At(value = "FIELD", target = "Ldemo/Target;values:[I", opcode = 180, args = "array=set"))
                private void set(int[] array, int index, int value) {
                    array[index] = value + 5;
                }

                @Redirect(method = "size", at = @At(value = "FIELD", target = "Ldemo/Target;values:[I", opcode = 180, args = "array=length"))
                private int length(int[] array) {
                    return array.length + 10;
                }

                @Redirect(method = "sum", at = @At(value = "FIELD", target = "Ldemo/Target;values:[I", opcode = 180, args = "array=get", ordinal = 1))
                private int second(int[] array, int index) {
                    return -1;
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("array redirect", () -> {
            var w = MixinTestSupport.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", MIXIN), "demo.Target", "demo.TargetMixin");
            Object t = w.newInstance();
            MixinTestSupport.eq("get", 1001, w.call(t, "read", 0));
            MixinTestSupport.eq("get reference array from a static handler", "b!", w.call(t, "readName", 1));
            w.call(t, "write", 2, 7);
            MixinTestSupport.eq("set adds five", 1201, w.call(t, "read", 2));
            MixinTestSupport.eq("length", 13, w.call(t, "size"));
            MixinTestSupport.eq("ordinal selects one access", 10 + -1 + 12, w.call(t, "sum"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
