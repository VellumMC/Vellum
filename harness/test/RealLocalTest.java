import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

public class RealLocalTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static String trace = "";

                public static void log(String s) {
                    trace += s + ";";
                }

                public static String take() {
                    String t = trace;
                    trace = "";
                    return t;
                }

                public int three(int a) {
                    int x = a + 1;
                    int y = a + 2;
                    int z = a + 3;
                    log("three");
                    return x + y + z;
                }

                public void loop(int n) {
                    for (int i = 0; i < n; i++) {
                        String s = "v" + i;
                        log(s);
                    }
                }

                public int mixed(float f, String name, long big, int k) {
                    return (int) f + name.length() + (int) big + k;
                }

                public int stores(int a) {
                    int p = a * 2;
                    String q = "q" + a;
                    int r = p + 5;
                    return r + q.length();
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import com.llamalad7.mixinextras.sugar.Local;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.ModifyVariable;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static AnnotationValue arrayed(AnnotationValue v) {
        return v instanceof AnnotationValue.OfString s ? AnnotationValue.ofArray(s) : v;
    }

    static byte[] nameAsArray(byte[] bytes) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethods((mb, me) -> {
            if (me instanceof RuntimeInvisibleParameterAnnotationsAttribute a) {
                List<List<Annotation>> out = new ArrayList<>();
                for (List<Annotation> list : a.parameterAnnotations()) {
                    List<Annotation> fixed = new ArrayList<>();
                    for (Annotation an : list) {
                        List<AnnotationElement> els = new ArrayList<>();
                        for (AnnotationElement e : an.elements()) {
                            els.add(e.name().equalsString("name") ? AnnotationElement.of("name", arrayed(e.value())) : e);
                        }
                        fixed.add(Annotation.of(an.classSymbol(), els));
                    }
                    out.add(fixed);
                }
                mb.with(RuntimeInvisibleParameterAnnotationsAttribute.of(out));
            } else {
                mb.with(me);
            }
        }));
    }

    static MixinTestSupport.Woven weave(UnaryOperator<byte[]> patch, String body) throws Exception {
        Path out = SugarKitTest.compile(Map.of("demo.Target", TARGET, "demo.TargetMixin", HEADER + body + "}\n"), true);
        URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, RealLocalTest.class.getClassLoader());
        byte[] targetBytes = Files.readAllBytes(out.resolve("demo/Target.class"));
        MixinSpec.MixinInfo info = MixinSpec.parse("test", patch.apply(Files.readAllBytes(out.resolve("demo/TargetMixin.class"))));
        byte[] woven = MixinWeaver.weave(targetBytes, List.of(info), resources, System.err);
        var loader = new MixinTestSupport.TestLoader(resources, "demo.Target", woven);
        return new MixinTestSupport.Woven(loader.loadClass("demo.Target"), loader);
    }

    public static void main(String[] args) throws Exception {
        String three = """
                @Inject(method = "three", at = @At(value = "INVOKE", target = "Ldemo/Target;log(Ljava/lang/String;)V"))
                private void h(CallbackInfoReturnable<Integer> cir, @Local(name = "y") int y, @Local(name = "z") int z) {
                    Target.log("y" + y + "z" + z);
                }
                """;
        MixinTestSupport.run("Local name given as a string", () -> {
            var w = weave(b -> b, three);
            w.call(w.newInstance(), "three", 10);
            MixinTestSupport.eq("by name", "y12z13;three;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("Local name given as the real array", () -> {
            var w = weave(RealLocalTest::nameAsArray, three);
            w.call(w.newInstance(), "three", 10);
            MixinTestSupport.eq("by name", "y12z13;three;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("Local still in the frame after its scope ends", () -> {
            var w = weave(b -> b, """
                    @Inject(method = "loop", at = @At(value = "INVOKE", target = "Ldemo/Target;log(Ljava/lang/String;)V", shift = At.Shift.AFTER))
                    private void h(CallbackInfo ci, @Local(name = "s") String s) {
                        Target.log("got" + s);
                    }
                    """);
            w.call(w.newInstance(), "loop", 2);
            MixinTestSupport.eq("after the last use", "v0;gotv0;v1;gotv1;", SugarKitTest.take(w));
            return null;
        });
        MixinTestSupport.run("ModifyVariable STORE by name skips the other stores", () -> {
            var w = weave(b -> b, """
                    @ModifyVariable(method = "stores", at = @At("STORE"), name = "r", require = 1)
                    private int bump(int v) {
                        return v + 100;
                    }
                    """);
            MixinTestSupport.eq("only r changed", 3 * 2 + 5 + 100 + 2, w.call(w.newInstance(), "stores", 3));
            return null;
        });
        MixinTestSupport.run("ModifyVariable with an unknown name fails the require", () -> {
            String err = SugarKitTest.error(() -> weave(b -> b, """
                    @ModifyVariable(method = "stores", at = @At("STORE"), name = "nope", require = 1)
                    private int bump(int v) {
                        return v + 100;
                    }
                    """));
            MixinTestSupport.check("required message", err != null && err.contains("required 1 injection(s) but made 0"));
            return null;
        });
        MixinTestSupport.run("ModifyVariable with an unknown name and no require is skipped", () -> {
            var w = weave(b -> b, """
                    @ModifyVariable(method = "stores", at = @At("STORE"), name = "nope")
                    private int bump(int v) {
                        return v + 100;
                    }
                    """);
            MixinTestSupport.eq("unchanged", 3 * 2 + 5 + 2, w.call(w.newInstance(), "stores", 3));
            return null;
        });
        MixinTestSupport.run("ModifyVariable handler takes a prefix of the target arguments", () -> {
            var w = weave(b -> b, """
                    @ModifyVariable(method = "mixed", at = @At("HEAD"), argsOnly = true, ordinal = 0)
                    private float bump(float v, float f, String name) {
                        return v + name.length();
                    }
                    """);
            MixinTestSupport.eq("prefix loaded", 2 + 3 + 3 + 7 + 1, w.call(w.newInstance(), "mixed", 2f, "abc", 7L, 1));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
