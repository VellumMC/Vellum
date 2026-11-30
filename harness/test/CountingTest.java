import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CountingTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public int field;

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                void act(String s) {
                }

                public String a(String s) {
                    return shout(s);
                }

                public String b(String s) {
                    return shout(s) + shout(s);
                }

                public void c(String s) {
                    act(s);
                }

                public void d(String s) {
                    act(s);
                    act(s);
                }

                public int e(int x) {
                    return x + 7;
                }

                public int f(int x) {
                    return x * 7;
                }

                public int g() {
                    return field;
                }
            }
            """;

    static final String SHOUT = "@At(value = \"INVOKE\", target = \"Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;\")";
    static final String ACT = "@At(value = \"INVOKE\", target = \"Ldemo/Target;act(Ljava/lang/String;)V\")";

    record Kind(String name, String handler, String methods, int total) {
    }

    static final List<Kind> KINDS = List.of(
            new Kind("wrapoperation", "@WrapOperation(method = METHODS, at = " + SHOUT + "ATTRS)\nstatic String h(String s, Operation<String> o) { return o.call(s); }",
                    "{\"a\", \"b\"}", 3),
            new Kind("modifyexpressionvalue", "@ModifyExpressionValue(method = METHODS, at = " + SHOUT + "ATTRS)\nstatic String h(String v) { return v; }",
                    "{\"a\", \"b\"}", 3),
            new Kind("wrapwithcondition", "@WrapWithCondition(method = METHODS, at = " + ACT + "ATTRS)\nstatic boolean h(Target t, String s) { return true; }",
                    "{\"c\", \"d\"}", 3),
            new Kind("modifyreturnvalue", "@ModifyReturnValue(method = METHODS, at = @At(\"RETURN\")ATTRS)\nstatic String h(String v) { return v; }",
                    "{\"a\", \"b\"}", 2),
            new Kind("wrapmethod", "@WrapMethod(method = METHODSATTRS)\nstatic String h(String s, Operation<String> o) { return o.call(s); }",
                    "{\"a\", \"b\"}", 2),
            new Kind("redirect", "@Redirect(method = METHODS, at = " + SHOUT + "ATTRS)\nstatic String h(String s) { return s; }",
                    "{\"a\", \"b\"}", 3),
            new Kind("modifyarg", "@ModifyArg(method = METHODS, at = " + SHOUT + "ATTRS)\nstatic String h(String s) { return s; }",
                    "{\"a\", \"b\"}", 3),
            new Kind("modifyargs", "@ModifyArgs(method = METHODS, at = " + SHOUT + "ATTRS)\nstatic void h(Args args) { }",
                    "{\"a\", \"b\"}", 3),
            new Kind("modifyconstant", "@ModifyConstant(method = METHODS, constant = @Constant(intValue = 7)ATTRS)\nstatic int h(int c) { return c; }",
                    "{\"e\", \"f\"}", 2));

    static String mixin(String name, int priority, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import com.llamalad7.mixinextras.injector.ModifyReturnValue;
                import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
                import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;
                import org.spongepowered.asm.mixin.injection.Constant;
                import org.spongepowered.asm.mixin.injection.ModifyArg;
                import org.spongepowered.asm.mixin.injection.ModifyArgs;
                import org.spongepowered.asm.mixin.injection.ModifyConstant;
                import org.spongepowered.asm.mixin.injection.Redirect;
                import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("BODY", body);
    }

    static String log(int defaultRequire, Object... nameAndPriorityAndBody) throws Exception {
        Map<String, String> src = new LinkedHashMap<>();
        src.put("demo.Target", TARGET);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < nameAndPriorityAndBody.length; i += 3) {
            String n = (String) nameAndPriorityAndBody[i];
            names.add(n);
            src.put("demo." + n, mixin(n, (Integer) nameAndPriorityAndBody[i + 1], (String) nameAndPriorityAndBody[i + 2]));
        }
        Path out = MixinTestSupport.compile(src);
        URLClassLoader res = new URLClassLoader(new URL[]{out.toUri().toURL()}, MixinTestSupport.class.getClassLoader());
        List<MixinSpec.MixinInfo> infos = new ArrayList<>();
        int order = 0;
        for (String n : names) {
            MixinSpec.MixinInfo info = MixinSpec.parse("testmod", Files.readAllBytes(out.resolve("demo/" + n + ".class")));
            info.order = order++;
            info.defaultRequire = defaultRequire;
            infos.add(info);
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(buf, true);
        MixinWeaver.weave(Files.readAllBytes(out.resolve("demo/Target.class")), infos, res, ps);
        return buf.toString();
    }

    static String handler(Kind k, String methods, String attrs) {
        return k.handler().replace("METHODS", methods).replace("ATTRS", attrs);
    }

    static String error(int defaultRequire, Object... args) {
        try {
            log(defaultRequire, args);
            return null;
        } catch (MixinSpec.MixinError e) {
            return e.getMessage();
        } catch (Exception e) {
            return "other: " + e;
        }
    }

    public static void main(String[] args) throws Exception {
        for (Kind k : KINDS) {
            String n = k.name();
            MixinTestSupport.run(n, () -> {
                String exact = log(0, "M", 1000, handler(k, k.methods(), ", require = " + k.total() + ", allow = " + k.total()));
                MixinTestSupport.check(n + " counted across all methods passes", !exact.contains("warning"));
                String tooFew = error(0, "M", 1000, handler(k, k.methods(), ", require = " + (k.total() + 1)));
                MixinTestSupport.check(n + " require unmet is an error naming mod mixin and target", tooFew != null && tooFew.contains("[testmod]")
                        && tooFew.contains("M#h") && tooFew.contains("demo/Target") && tooFew.contains("required " + (k.total() + 1)));
                String tooMany = error(0, "M", 1000, handler(k, k.methods(), ", allow = " + (k.total() - 1)));
                MixinTestSupport.check(n + " allow exceeded is an error", tooMany != null && tooMany.contains("allowed at most " + (k.total() - 1)));
                String warned = log(0, "M", 1000, handler(k, k.methods(), ", expect = " + (k.total() + 1)));
                MixinTestSupport.check(n + " expect unmet is only a warning", warned.contains("warning") && warned.contains("expected " + (k.total() + 1)));
                String none = error(0, "M", 1000, handler(k, "\"nothing\"", ", require = 1"));
                MixinTestSupport.check(n + " require 1 with no site is an error", none != null && none.contains("required 1"));
                String dflt = error(1, "M", 1000, handler(k, "\"nothing\"", ""));
                MixinTestSupport.check(n + " default require applies", dflt != null && dflt.contains("default require"));
                String relaxed = error(1, "M", 1000, handler(k, k.methods(), ", require = 0"));
                MixinTestSupport.check(n + " explicit require overrides the default", relaxed == null);
                String quiet = log(0, "M", 1000, handler(k, "\"nothing\"", ""));
                MixinTestSupport.check(n + " no require and no match only warns", quiet.contains("warning"));
                return null;
            });
        }
        MixinTestSupport.run("per handler counting", () -> {
            Kind k = KINDS.get(0);
            String first = handler(k, "\"a\"", ", require = 1, allow = 1");
            String second = handler(k, "\"b\"", ", require = 2, allow = 2");
            MixinTestSupport.check("two handlers counted separately", error(0, "M", 1000, first.replace("h(", "h1(") + "\n" + second) == null);
            return null;
        });
        MixinTestSupport.run("redirect conflicts", () -> {
            String red = "@Redirect(method = \"a\", at = " + SHOUT + "ATTRS)\nstatic String h(String s) { return \"TAG\"; }";
            String low = red.replace("ATTRS", ", require = 1").replace("TAG", "low");
            String high = red.replace("ATTRS", "").replace("TAG", "high");
            String lowOnly = red.replace("ATTRS", ", require = 1").replace("TAG", "low");
            String highRequired = red.replace("ATTRS", ", require = 1").replace("TAG", "high");
            MixinTestSupport.check("lower priority number wins, the loser is not an error", error(0, "Low", 500, low, "High", 1000, high) == null);
            MixinTestSupport.check("registration order does not decide", error(0, "High", 1000, high, "Low", 500, low) == null);
            String lost = error(0, "Low", 500, lowOnly, "High", 1000, highRequired);
            MixinTestSupport.check("the losing handler made no injection", lost != null && lost.contains("High#h") && lost.contains("required 1"));
            String equal = error(0, "Low", 1000, low, "High", 1000, high);
            MixinTestSupport.check("equal priority is a conflict error", equal != null && equal.contains("conflict"));
            String ordinal = SHOUT.substring(0, SHOUT.length() - 1) + ", ordinal = ORD)";
            String onB = red.replace("\"a\"", "\"b\"").replace(SHOUT, ordinal);
            MixinTestSupport.check("different instructions do not conflict", error(0, "Low", 1000,
                    onB.replace("ATTRS", ", require = 1").replace("ORD", "0").replace("TAG", "x"), "High", 1000,
                    onB.replace("ATTRS", ", require = 1").replace("ORD", "1").replace("TAG", "y")) == null);
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
