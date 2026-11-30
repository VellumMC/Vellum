import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;

public class RealLabelsTest {
    static final String NOTE = """
            package demo;

            import java.lang.annotation.ElementType;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;
            import java.lang.annotation.Target;

            @Target(ElementType.TYPE_USE)
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Note {
            }
            """;

    static final String TARGET = """
            package demo;

            import java.util.List;

            public class Target {
                static String shout(String s) {
                    return s.toUpperCase();
                }

                public String work(String s) {
                    List<@Note String> items = List.of(s);
                    String r = shout(items.get(0));
                    return r;
                }
            }
            """;

    static final String MIXIN = """
            package demo;

            import com.llamalad7.mixinextras.injector.ModifyReturnValue;
            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Redirect;

            @Mixin(Target.class)
            public class M {
                @Redirect(method = "work", at = @At(value = "INVOKE", target = "Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;"))
                private String redir(String s) {
                    return s + "!";
                }

                @ModifyReturnValue(method = "work", at = @At("RETURN"))
                private String ret(String v) {
                    return v + "?";
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("local type annotations follow moved code", () -> {
            Path out = MixinTestSupport.compile(MixinTestSupport.sources("demo.Note", NOTE, "demo.Target", TARGET, "demo.M", MIXIN));
            URLClassLoader resources = new URLClassLoader(new URL[]{out.toUri().toURL()}, RealLabelsTest.class.getClassLoader());
            MixinSpec.MixinInfo info = MixinSpec.parse("test", Files.readAllBytes(out.resolve("demo/M.class")));
            byte[] woven = MixinWeaver.weave(Files.readAllBytes(out.resolve("demo/Target.class")), List.of(info), resources, System.err);
            StringWriter sw = new StringWriter();
            CheckClassAdapter.verify(new ClassReader(woven), resources, false, new PrintWriter(sw));
            MixinTestSupport.eq("class checks clean", "", sw.toString());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
