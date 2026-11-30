import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class AccessWidenerTest {
    static final String TARGET = """
            package demo;

            final class Target {
                private final int secret = 3;
                private int hidden() {
                    return 4;
                }
                protected void guarded() {
                }
                static final class Inner {
                }
            }
            """;

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("access widener flags", () -> {
            Map<String, String> src = new LinkedHashMap<>();
            src.put("demo.Target", TARGET);
            Path out = SugarKitTest.compile(src, true);
            byte[] bytes = Files.readAllBytes(out.resolve("demo/Target.class"));
            AccessWidener aw = new AccessWidener();
            aw.parse("""
                    accessWidener v2 named
                    accessible class demo/Target
                    extendable class demo/Target
                    accessible field demo/Target secret I
                    mutable field demo/Target secret I
                    accessible method demo/Target hidden ()I
                    extendable method demo/Target guarded ()V
                    """);
            byte[] widened = aw.apply(bytes, "demo/Target");
            URLClassLoader cl = new URLClassLoader(new URL[0], AccessWidenerTest.class.getClassLoader()) {
                Class<?> define() {
                    return defineClass("demo.Target", widened, 0, widened.length);
                }
            };
            Class<?> c = (Class<?>) cl.getClass().getDeclaredMethod("define").invoke(cl);
            MixinTestSupport.check("class public and not final", Modifier.isPublic(c.getModifiers()) && !Modifier.isFinal(c.getModifiers()));
            var f = c.getDeclaredField("secret");
            MixinTestSupport.check("field public and mutable", Modifier.isPublic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers()));
            MixinTestSupport.check("method public", Modifier.isPublic(c.getDeclaredMethod("hidden").getModifiers()));
            MixinTestSupport.check("method extendable", !Modifier.isFinal(c.getDeclaredMethod("guarded").getModifiers()));
            return null;
        });
        MixinTestSupport.run("untouched class is returned as is", () -> {
            AccessWidener aw = new AccessWidener();
            aw.parse("accessWidener v2 named\naccessible class other/Thing\n");
            byte[] b = {1, 2, 3};
            MixinTestSupport.check("same bytes", aw.apply(b, "demo/Target") == b);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
