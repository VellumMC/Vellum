import java.util.LinkedHashMap;
import java.util.Map;

public class RealExprWildTest {
    static final String TARGET = """
            package demo;

            import java.util.List;
            import java.util.function.Predicate;

            public class Target {
                public static int sf;
                public int cnt;
                public String field;

                static {
                    sf = base();
                }

                static int base() {
                    return 5;
                }

                public static class B {
                    public B a(int x) {
                        return this;
                    }

                    public B b() {
                        return this;
                    }

                    public String c() {
                        return "c";
                    }
                }

                public String trimmed() {
                    return this.get().trim();
                }

                public String get() {
                    return "v";
                }

                public int num() {
                    return 0;
                }

                public void assign() {
                    this.field = this.get();
                }

                public String local() {
                    String s = this.get();
                    return s + "!";
                }

                public String chain() {
                    return new B().a(1).b().c();
                }

                public Object cast(Object o) {
                    return ((String) o).trim();
                }

                public Object make() {
                    return new StringBuilder("a");
                }

                public boolean useRef(List<String> l) {
                    return l.stream().filter(String::isEmpty).count() > 0;
                }

                public String same(Object a, Object b) {
                    return a == b ? "same" : "diff";
                }

                public String nul(Object a) {
                    return a == null ? "null" : "set";
                }

                public String zero() {
                    if (this.num() == 0) {
                        return "zero";
                    }
                    return "nz";
                }

                public long lcmp(long a, long b) {
                    if (a < b) {
                        return 1;
                    }
                    return 2;
                }

                public void setCnt(int v) {
                    this.cnt = v;
                }
            }
            """;

    static String mixin(String defs, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.expression.Definition;
                import com.llamalad7.mixinextras.expression.Expression;
                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
                import java.util.function.Predicate;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;
                import org.spongepowered.asm.mixin.injection.ModifyArg;

                DEFS
                @Mixin(value = Target.class)
                public class Main {
                BODY
                }
                """.replace("DEFS", defs).replace("BODY", body);
    }

    static MixinTestSupport.Woven weave(String defs, String body) throws Exception {
        Map<String, String> src = new LinkedHashMap<>();
        src.put("demo.Target", TARGET);
        src.put("demo.Main", mixin(defs, body));
        return MixinTestSupport.weave(src, "demo.Target", "demo.Main");
    }

    static String mev(String method, String expression, String type, String body) {
        return "@Expression(\"" + expression.replace("\"", "\\\"") + "\")\n@ModifyExpressionValue(method = \"" + method + "\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                + "private static " + type + " handler(" + type + " v) {\n" + body + "\n}\n";
    }

    static String wrap(String method, String expression, String params, String body) {
        return "@Expression(\"" + expression + "\")\n@WrapOperation(method = \"" + method + "\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                + "private static boolean handler(" + params + ") {\n" + body + "\n}\n";
    }

    static final String GET = "@Definition(id = \"get\", method = \"Ldemo/Target;get()Ljava/lang/String;\")\n";
    static final String NUM = "@Definition(id = \"num\", method = \"Ldemo/Target;num()I\")\n";
    static final String CHAIN = "@Definition(id = \"a\", method = \"Ldemo/Target$B;a(I)Ldemo/Target$B;\")\n";

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("wildcard member name in an assignment", () -> {
            var w = weave(GET, mev("assign", "?.? = @(?.get())", "String", "return v + \"X\";"));
            Object t = w.newInstance();
            w.call(t, "assign");
            MixinTestSupport.eq("stored value modified", "vX", w.get(t, "field"));
            return null;
        });
        MixinTestSupport.run("wildcard local assignment", () -> {
            var w = weave(GET, mev("local", "? = @(this.get())", "String", "return v + \"X\";"));
            MixinTestSupport.eq("local value modified", "vX!", w.call(w.newInstance(), "local"));
            return null;
        });
        MixinTestSupport.run("wildcard method names in a chain", () -> {
            var w = weave(CHAIN, mev("chain", "@(?.a(?).?().?())", "String", "return v + \"X\";"));
            MixinTestSupport.eq("chain matched", "cX", w.call(w.newInstance(), "chain"));
            var miss = weave(CHAIN, mev("chain", "@(?.a(?).?().?(?))", "String", "return v + \"X\";"));
            MixinTestSupport.eq("argument count still checked", "c", miss.call(miss.newInstance(), "chain"));
            return null;
        });
        MixinTestSupport.run("wildcard cast and new type", () -> {
            var c = weave("", mev("cast", "@((?) ?)", "String", "return v + \"!\";"));
            MixinTestSupport.eq("cast to anything", "a !", c.call(c.newInstance(), "cast", "a "));
            var n = weave("", mev("make", "new ?(@(\"a\"))", "String", "return v + \"b\";"));
            MixinTestSupport.eq("new of anything", "ab", n.call(n.newInstance(), "make").toString());
            return null;
        });
        MixinTestSupport.run("method reference", () -> {
            String defs = "@Definition(id = \"filter\", method = \"Ljava/util/stream/Stream;filter(Ljava/util/function/Predicate;)Ljava/util/stream/Stream;\")\n"
                    + "@Definition(id = \"isEmpty\", method = \"Ljava/lang/String;isEmpty()Z\")\n";
            String h = "@Expression(\"?.filter(::isEmpty)\")\n@ModifyArg(method = \"useRef\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                    + "private static Predicate<String> handler(Predicate<String> p) {\nreturn s -> true;\n}\n";
            var w = weave(defs, h);
            MixinTestSupport.eq("argument replaced", true, w.call(w.newInstance(), "useRef", java.util.List.of("a")));
            var miss = weave(defs.replace("isEmpty", "isBlank"), h.replace("isEmpty", "isBlank").replace("isBlank()Z", "isBlank()Z"));
            MixinTestSupport.eq("other method not matched", false, miss.call(miss.newInstance(), "useRef", java.util.List.of("a")));
            return null;
        });
        MixinTestSupport.run("modify a comparison", () -> {
            var w = weave("", mev("same", "? == ?", "boolean", "return !v;"));
            Object t = w.newInstance();
            Object o = new Object();
            MixinTestSupport.eq("equal flipped", "diff", w.call(t, "same", o, o));
            MixinTestSupport.eq("different flipped", "same", w.call(t, "same", o, new Object()));
            var ne = weave("", mev("same", "? != ?", "boolean", "return !v;"));
            MixinTestSupport.eq("not equal form flips the same way", "diff", ne.call(ne.newInstance(), "same", o, o));
            var id = weave("", mev("same", "? != ?", "boolean", "return v;"));
            MixinTestSupport.eq("identity keeps the branch", "same", id.call(id.newInstance(), "same", o, o));
            var nul = weave("", mev("nul", "? == null", "boolean", "return !v;"));
            MixinTestSupport.eq("null check", "set", nul.call(nul.newInstance(), "nul", (Object) null));
            var z = weave(NUM, mev("zero", "this.num() == 0", "boolean", "return !v;"));
            MixinTestSupport.eq("zero compare", "nz", z.call(z.newInstance(), "zero"));
            return null;
        });
        MixinTestSupport.run("wrap a comparison", () -> {
            var w = weave("", wrap("same", "? == ?", "Object a, Object b, Operation<Boolean> op", "return !op.call(a, b);"));
            Object o = new Object();
            MixinTestSupport.eq("operands and flip", "diff", w.call(w.newInstance(), "same", o, o));
            var keep = weave("", wrap("same", "? == ?", "Object a, Object b, Operation<Boolean> op", "return op.call(a, b);"));
            MixinTestSupport.eq("call keeps the result", "same", keep.call(keep.newInstance(), "same", o, o));
            MixinTestSupport.eq("call keeps the other result", "diff", keep.call(keep.newInstance(), "same", o, new Object()));
            var nul = weave("", wrap("nul", "? == null", "Object a, Operation<Boolean> op", "return false;"));
            MixinTestSupport.eq("null check forced", "set", nul.call(nul.newInstance(), "nul", (Object) null));
            var l = weave("", wrap("lcmp", "? < ?", "long a, long b, Operation<Boolean> op", "return !op.call(a, b);"));
            MixinTestSupport.eq("long operands", 2L, l.call(l.newInstance(), "lcmp", 5L, 10L));
            MixinTestSupport.eq("long operands other side", 1L, l.call(l.newInstance(), "lcmp", 50L, 10L));
            return null;
        });
        MixinTestSupport.run("modify the value being stored", () -> {
            String f = "@Definition(id = \"cnt\", field = \"Ldemo/Target;cnt:I\")\n";
            var w = weave(f, mev("setCnt", "this.cnt = ?", "int", "return v + 100;"));
            Object t = w.newInstance();
            w.call(t, "setCnt", 1);
            MixinTestSupport.eq("putfield value", 101, w.get(t, "cnt"));
            String s = "@Definition(id = \"sf\", field = \"Ldemo/Target;sf:I\")\n";
            var st = weave(s, mev("<clinit>", "sf = ?", "int", "return v + 100;"));
            MixinTestSupport.eq("putstatic value", 105, st.target.getField("sf").get(null));
            var at = weave("", "@ModifyExpressionValue(method = \"<clinit>\", at = @At(value = \"FIELD\", target = \"Ldemo/Target;sf:I\", opcode = 179))\n"
                    + "private static int handler(int v) {\nreturn v + 200;\n}\n");
            MixinTestSupport.eq("explicit putstatic At", 205, at.target.getField("sf").get(null));
            return null;
        });
        MixinTestSupport.run("expression sees through an earlier value handler", () -> {
            Map<String, String> src = new LinkedHashMap<>();
            src.put("demo.Target", TARGET);
            src.put("demo.Arg", mixin("", "@ModifyExpressionValue(method = \"trimmed\", at = @At(value = \"INVOKE\", target = \"Ldemo/Target;get()Ljava/lang/String;\"))\n"
                    + "private static String handler(String v) {\nreturn v + \" \";\n}\n").replace("class Main", "class Arg"));
            src.put("demo.Main", mixin("@Definition(id = \"get\", method = \"Ldemo/Target;get()Ljava/lang/String;\")\n"
                    + "@Definition(id = \"trim\", method = \"Ljava/lang/String;trim()Ljava/lang/String;\")\n",
                    "@Expression(\"this.get().trim()\")\n@WrapOperation(method = \"trimmed\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                            + "private static String handler(String s, Operation<String> op) {\nreturn op.call(s) + \"|\" + s.length();\n}\n"));
            var w = MixinTestSupport.weave(src, "demo.Target", "demo.Arg", "demo.Main");
            MixinTestSupport.eq("both applied", "v|2", w.call(w.newInstance(), "trimmed").toString());
            return null;
        });
        MixinTestSupport.run("expression sees through an earlier ModifyArg", () -> {
            Map<String, String> src = new LinkedHashMap<>();
            src.put("demo.Target", TARGET);
            src.put("demo.Arg", mixin("", "@ModifyArg(method = \"make\", at = @At(value = \"INVOKE\", target = \"Ljava/lang/StringBuilder;<init>(Ljava/lang/String;)V\"))\n"
                    + "private static String handler(String v) {\nreturn v + \"1\";\n}\n").replace("class Main", "class Arg"));
            src.put("demo.Main", mixin("", mev("make", "new ?(@(\"a\"))", "String", "return v + \"2\";")));
            var w = MixinTestSupport.weave(src, "demo.Target", "demo.Arg", "demo.Main");
            MixinTestSupport.eq("both applied", "a21", w.call(w.newInstance(), "make").toString());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
