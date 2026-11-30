import java.util.LinkedHashMap;
import java.util.Map;

public class ExpressionMoreTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static int counter = 1;

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                static String concat(String s, long l, double d, Object o) {
                    return s + l + d + o;
                }

                public String lits() {
                    return concat("a", 5L, 1.5, null);
                }

                public int neg(int x) {
                    return -x + 1;
                }

                public int[] arr(int n) {
                    return new int[n];
                }

                public Class<?> cls() {
                    return String.class;
                }

                public int nullCheck(Object o) {
                    if (o == null) {
                        return 1;
                    }
                    return 2;
                }

                public int zero(int x) {
                    if (x == 0) {
                        return 1;
                    }
                    return 2;
                }

                public long lcmp(long a, long b) {
                    if (a < b) {
                        return 1;
                    }
                    return 2;
                }

                public int shift(int x) {
                    return x << 2 | 1;
                }

                public void setCounter(int v) {
                    counter = v;
                }

                public String run(String s) {
                    return shout(s) + "!";
                }
            }
            """;

    static String mixin(String name, int priority, String classDefs, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.expression.Definition;
                import com.llamalad7.mixinextras.expression.Expression;
                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;

                CLASSDEFS
                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("CLASSDEFS", classDefs).replace("BODY", body);
    }

    static final String SHOUT_DEF = "@Definition(id = \"shout\", method = \"Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;\")\n";

    static String mev(String method, String expression, String type, String body) {
        return "@Expression(\"" + expression.replace("\"", "\\\"") + "\")\n@ModifyExpressionValue(method = \"" + method + "\", at = @At(\"MIXINEXTRAS:EXPRESSION\")"
                + ")\nprivate static " + type + " handler(" + type + " v) {\n" + body + "\n}\n";
    }

    static MixinTestSupport.Woven weave(Object... nameClassDefsBodyPriority) throws Exception {
        Map<String, String> src = new LinkedHashMap<>();
        src.put("demo.Target", TARGET);
        String[] names = new String[nameClassDefsBodyPriority.length / 4];
        for (int i = 0; i < names.length; i++) {
            String n = (String) nameClassDefsBodyPriority[i * 4];
            names[i] = "demo." + n;
            src.put(names[i], mixin(n, (Integer) nameClassDefsBodyPriority[i * 4 + 3], (String) nameClassDefsBodyPriority[i * 4 + 1],
                    (String) nameClassDefsBodyPriority[i * 4 + 2]));
        }
        return MixinTestSupport.weave(src, "demo.Target", names);
    }

    static MixinTestSupport.Woven one(String body) throws Exception {
        return weave("Main", "", body, 1000);
    }

    static String failure(String body) {
        try {
            one(body);
            return null;
        } catch (MixinSpec.MixinError e) {
            return e.getMessage();
        } catch (Exception e) {
            return "other: " + e;
        }
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("literals and static calls", () -> {
            String defs = "@Definition(id = \"Target\", type = Target.class)\n@Definition(id = \"concat\", method = \"Ldemo/Target;concat(Ljava/lang/String;JDLjava/lang/Object;)Ljava/lang/String;\")\n";
            var w = one(defs + mev("lits", "Target.concat(\"a\", 5L, 1.5, null)", "String", "return v + \"!\";"));
            MixinTestSupport.eq("string long double and null literals", "a51.5null!", w.call(w.newInstance(), "lits"));
            var miss = one(defs + mev("lits", "Target.concat(\"b\", 5L, 1.5, null)", "String", "return v + \"!\";"));
            MixinTestSupport.eq("another literal does not match", "a51.5null", miss.call(miss.newInstance(), "lits"));
            var wrongLong = one(defs + mev("lits", "Target.concat(\"a\", 5, 1.5, null)", "String", "return v + \"!\";"));
            MixinTestSupport.eq("an int literal does not match a long", "a51.5null", wrongLong.call(wrongLong.newInstance(), "lits"));
            var bare = one(defs + mev("lits", "concat(?, ?, ?, ?)", "String", "return v + \"!\";"));
            MixinTestSupport.eq("static call without a type receiver", "a51.5null!", bare.call(bare.newInstance(), "lits"));
            return null;
        });
        MixinTestSupport.run("unary and shifts", () -> {
            var n = one(mev("neg", "@(-?)", "int", "return v + 100;"));
            MixinTestSupport.eq("negation", 98, n.call(n.newInstance(), "neg", 3));
            var s = one(mev("shift", "@(? << 2) | 1", "int", "return v + 10;"));
            MixinTestSupport.eq("shift inside or", 15, s.call(s.newInstance(), "shift", 1));
            return null;
        });
        MixinTestSupport.run("arrays and class literals", () -> {
            var a = one("@Definition(id = \"int\", type = int.class)\n" + mev("arr", "new int[?]", "int[]", "return new int[v.length + 1];"));
            MixinTestSupport.eq("new array", 6, ((int[]) a.call(a.newInstance(), "arr", 5)).length);
            var c = one("@Definition(id = \"String\", type = String.class)\n" + mev("cls", "String.class", "Class<?>", "return Integer.class;"));
            MixinTestSupport.eq("class literal", Integer.class, c.call(c.newInstance(), "cls"));
            return null;
        });
        MixinTestSupport.run("comparisons", () -> {
            var n = one(mev("nullCheck", "@(?) == null", "Object", "return null;"));
            MixinTestSupport.eq("comparison with null", 1, n.call(n.newInstance(), "nullCheck", "x"));
            var z = one(mev("zero", "@(?) == 0", "int", "return 0;"));
            MixinTestSupport.eq("comparison with zero", 1, z.call(z.newInstance(), "zero", 9));
            var l = one(mev("lcmp", "@(?) < ?", "long", "return v + 100L;"));
            MixinTestSupport.eq("long comparison operand", 2L, l.call(l.newInstance(), "lcmp", 5L, 10L));
            MixinTestSupport.eq("long comparison unchanged side", 1L, l.call(l.newInstance(), "lcmp", -500L, 10L));
            return null;
        });
        MixinTestSupport.run("static field assignment", () -> {
            var w = one("@Definition(id = \"counter\", field = \"Ldemo/Target;counter:I\")\n@Expression(\"counter = ?\")\n"
                    + "@WrapWithCondition(method = \"setCounter\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\nprivate static boolean handler(int v) {\nreturn v > 0;\n}\n");
            Object t = w.newInstance();
            w.call(t, "setCounter", -1);
            MixinTestSupport.eq("blocked", 1, w.target.getField("counter").get(null));
            w.call(t, "setCounter", 9);
            MixinTestSupport.eq("allowed", 9, w.target.getField("counter").get(null));
            return null;
        });
        MixinTestSupport.run("class level definitions", () -> {
            var w = weave("Main", SHOUT_DEF, mev("run", "shout(?)", "String", "return v + \"<c>\";"), 1000);
            MixinTestSupport.eq("definition on the mixin class", "HI<c>!", w.call(w.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("stacked handlers on one expression", () -> {
            var w = weave("Alpha", SHOUT_DEF, mev("run", "shout(?)", "String", "return v + \"A\";"), 500,
                    "Beta", SHOUT_DEF, mev("run", "shout(?)", "String", "return v + \"B\";"), 1000);
            MixinTestSupport.eq("modify expression value order", "HIAB!", w.call(w.newInstance(), "run", "hi"));
            String wrap = SHOUT_DEF + "@Expression(\"shout(?)\")\n@WrapOperation(method = \"run\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                    + "private static String handler(String s, Operation<String> original) {\nreturn original.call(s + \"~\") + \"[~]\";\n}\n";
            var c = weave("Alpha", "", wrap.replace("~", "A"), 500, "Beta", "", wrap.replace("~", "B"), 1000);
            MixinTestSupport.eq("wrapoperation chain by expression", "HIBA[A][B]!", c.call(c.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("errors", () -> {
            String unknown = failure(mev("run", "nothing(?)", "String", "return v;"));
            MixinTestSupport.check("unknown definition id", unknown != null && unknown.contains("'nothing'") && unknown.contains("Main#handler"));
            String parse = failure(SHOUT_DEF + mev("run", "shout(", "String", "return v;"));
            MixinTestSupport.check("syntax error", parse != null && parse.contains("shout("));
            String missing = failure("@ModifyExpressionValue(method = \"run\", at = @At(\"MIXINEXTRAS:EXPRESSION\"))\n"
                    + "private static String handler(String v) {\nreturn v;\n}\n");
            MixinTestSupport.check("missing @Expression", missing != null && missing.contains("@Expression"));
            String unmet = failure(SHOUT_DEF + "@Expression(\"shout(\\\"zzz\\\")\")\n@ModifyExpressionValue(method = \"run\", at = @At(\"MIXINEXTRAS:EXPRESSION\"), require = 1)\n"
                    + "private static String handler(String v) {\nreturn v;\n}\n");
            MixinTestSupport.check("require counts expression sites", unmet != null && unmet.contains("required 1"));
            String bang = failure(SHOUT_DEF + mev("run", "!shout(?)", "String", "return v;"));
            MixinTestSupport.check("unsupported operator is named", bang != null && bang.contains("'!'"));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
