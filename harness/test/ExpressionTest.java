public class ExpressionTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public int hp = 20;
                public static int LIMIT = 5;
                public StringBuilder log = new StringBuilder();

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String helper(String s, int n) {
                    return s + n;
                }

                void act(String s) {
                    log.append(s);
                }

                public String greet(String s) {
                    return shout(s) + "!";
                }

                public String pick(String s) {
                    return helper(s, 1) + "/" + helper(s, 2);
                }

                public String trimmed(String s) {
                    return shout(s.trim());
                }

                public int compare(Target o) {
                    return hp * 100 + o.hp;
                }

                public int readLimit() {
                    return LIMIT + 1;
                }

                public int calc(int a, int b) {
                    return a * b + 3;
                }

                public long wide(long a, double b) {
                    return (long) (a * b);
                }

                public Object make(String s) {
                    return new StringBuilder(s);
                }

                public boolean check(Object o) {
                    return o instanceof String;
                }

                public void setHp(int v) {
                    this.hp = v;
                }

                public void doAct(String s) {
                    act(s);
                    act(s + s);
                }

                public String branchy(String s) {
                    if (s.length() > 3) {
                        return "long";
                    }
                    return "short";
                }

                public int arr(int[] a, int i) {
                    return a[i] + a.length;
                }

                public String either(boolean f, String s, String t) {
                    return f ? shout(s) : shout(t);
                }

                public String twice(String s) {
                    return shout(s) + shout(s + s);
                }

                public String cast(Object o) {
                    return (String) o;
                }
            }
            """;

    static String mixin(String name, int priority, String body) {
        return """
                package demo;

                import com.llamalad7.mixinextras.expression.Definition;
                import com.llamalad7.mixinextras.expression.Expression;
                import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
                import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
                import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
                import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
                import com.llamalad7.mixinextras.sugar.Local;
                import org.spongepowered.asm.mixin.Mixin;
                import org.spongepowered.asm.mixin.injection.At;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("BODY", body);
    }

    static final java.util.Map<String, String> H = new java.util.LinkedHashMap<>();

    static void h(String name, String source) {
        H.put(name, source);
    }

    static final String SHOUT_DEF = "@Definition(id = \"shout\", method = \"Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;\")\n";
    static final String HELPER_DEF = "@Definition(id = \"helper\", method = \"Ldemo/Target;helper(Ljava/lang/String;I)Ljava/lang/String;\")\n";
    static final String HP_DEF = "@Definition(id = \"hp\", field = \"Ldemo/Target;hp:I\")\n";

    static String mev(String method, String expression, String type, String body) {
        return "@Expression(\"" + expression + "\")\n@ModifyExpressionValue(method = \"" + method + "\", at = @At(value = \"MIXINEXTRAS:EXPRESSION\"))\n"
                + "private static " + type + " handler(" + type + " v) {\n" + body + "\n}\n";
    }

    static {
        h("wrapShout", SHOUT_DEF + """
                @Expression("shout(?)")
                @WrapOperation(method = "greet", at = @At(value = "MIXINEXTRAS:EXPRESSION"))
                private static String handler(String s, Operation<String> original) {
                    return original.call(s + "?") + "<w>";
                }
                """);
        h("secondHelper", HELPER_DEF + mev("pick", "this.helper(?, 2)", "String", "return v + \"<2>\";"));
        h("anyHelper", HELPER_DEF + mev("pick", "this.helper(...)", "String", "return \"(\" + v + \")\";"));
        h("trimArg", SHOUT_DEF + "@Definition(id = \"trim\", method = \"Ljava/lang/String;trim()Ljava/lang/String;\")\n"
                + mev("trimmed", "shout(@(?.trim()))", "String", "return v + \"a\";"));
        h("ownHp", HP_DEF + mev("compare", "this.hp", "int", "return v + 1;"));
        h("staticField", "@Definition(id = \"LIMIT\", field = \"Ldemo/Target;LIMIT:I\")\n" + mev("readLimit", "LIMIT", "int", "return v * 10;"));
        h("product", "@Definition(id = \"a\", local = @Local(ordinal = 0))\n@Definition(id = \"b\", local = @Local(ordinal = 1))\n"
                + mev("calc", "a * b", "int", "return v + 1000;"));
        h("productSwapped", "@Definition(id = \"a\", local = @Local(ordinal = 1))\n@Definition(id = \"b\", local = @Local(ordinal = 0))\n"
                + mev("calc", "a * b", "int", "return v + 1000;"));
        h("localByIndex", "@Definition(id = \"x\", local = @Local(index = 2))\n" + mev("calc", "@(x)", "int", "return v + 7;"));
        h("sum", mev("calc", "@(? + 3)", "int", "return v * 2;"));
        h("wideProduct", mev("wide", "? * ?", "double", "return v + 0.5;"));
        h("newBuilder", "@Definition(id = \"StringBuilder\", type = StringBuilder.class)\n" + """
                @Expression("new StringBuilder(?)")
                @WrapOperation(method = "make", at = @At(value = "MIXINEXTRAS:EXPRESSION"))
                private static StringBuilder handler(String s, Operation<StringBuilder> original) {
                    return original.call(s + "!");
                }
                """);
        h("instance", "@Definition(id = \"String\", type = String.class)\n" + """
                @Expression("? instanceof String")
                @WrapOperation(method = "check", at = @At(value = "MIXINEXTRAS:EXPRESSION"))
                private static boolean handler(Object o, Operation<Boolean> original) {
                    return !original.call(o);
                }
                """);
        h("guardHp", HP_DEF + """
                @Expression("this.hp = ?")
                @WrapWithCondition(method = "setHp", at = @At(value = "MIXINEXTRAS:EXPRESSION"))
                private static boolean handler(Target t, int v) {
                    return v >= 0;
                }
                """);
        h("secondAct", "@Definition(id = \"act\", method = \"Ldemo/Target;act(Ljava/lang/String;)V\")\n" + """
                @Expression("this.act(?)")
                @WrapWithCondition(method = "doAct", at = @At(value = "MIXINEXTRAS:EXPRESSION", ordinal = 1))
                private static boolean handler(Target t, String s) {
                    return false;
                }
                """);
        h("wrapMul", """
                @Expression("? * ?")
                @WrapOperation(method = "calc", at = @At(value = "MIXINEXTRAS:EXPRESSION"))
                private static int handler(int a, int b, Operation<Integer> original) {
                    return original.call(a, b + 1);
                }
                """);
        h("comparison", "@Definition(id = \"length\", method = \"Ljava/lang/String;length()I\")\n"
                + mev("branchy", "@(?.length()) > 3", "int", "return v + 10;"));
        h("arrays", mev("arr", "@(?[?]) + ?.length", "int", "return v * 100;"));
        h("either", SHOUT_DEF + mev("either", "shout(?)", "String", "return v + \"#\";"));
        h("secondShout", SHOUT_DEF + "@Expression(\"shout(?)\")\n@ModifyExpressionValue(method = \"twice\", at = @At(value = \"MIXINEXTRAS:EXPRESSION\", ordinal = 1))\n"
                + "private static String handler(String v) {\nreturn v + \"#\";\n}\n");
        h("castValue", "@Definition(id = \"String\", type = String.class)\n" + mev("cast", "(String) ?", "String", "return v + \"$\";"));
    }

    static MixinTestSupport.Woven weave(String... namePriorityBody) throws Exception {
        java.util.Map<String, String> src = new java.util.LinkedHashMap<>();
        src.put("demo.Target", TARGET);
        String[] names = new String[namePriorityBody.length / 3];
        for (int i = 0; i < names.length; i++) {
            names[i] = "demo." + namePriorityBody[i * 3];
            src.put(names[i], mixin(namePriorityBody[i * 3], Integer.parseInt(namePriorityBody[i * 3 + 1]), namePriorityBody[i * 3 + 2]));
        }
        return MixinTestSupport.weave(src, "demo.Target", names);
    }

    static MixinTestSupport.Woven one(String name) throws Exception {
        return weave("Main", "1000", H.get(name));
    }

    static String failure(String body) {
        try {
            weave("Bad", "1000", body);
            return null;
        } catch (MixinSpec.MixinError e) {
            return e.getMessage();
        } catch (Exception e) {
            return "other: " + e;
        }
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("method calls", () -> {
            var w = one("wrapShout");
            MixinTestSupport.eq("call with wildcard argument", "HI?<w>!", w.call(w.newInstance(), "greet", "hi"));
            var p = one("secondHelper");
            MixinTestSupport.eq("literal argument selects one call", "a1/a2<2>", p.call(p.newInstance(), "pick", "a"));
            var e = one("anyHelper");
            MixinTestSupport.eq("ellipsis matches any arguments", "(a1)/(a2)", e.call(e.newInstance(), "pick", "a"));
            var c = one("trimArg");
            MixinTestSupport.eq("capture marker moves the site to the argument", "XA", c.call(c.newInstance(), "trimmed", " x "));
            return null;
        });
        MixinTestSupport.run("fields", () -> {
            var w = one("ownHp");
            Object t = w.newInstance();
            Object other = w.newInstance();
            w.call(other, "setHp", 7);
            MixinTestSupport.eq("this.hp only touches the own field", 21 * 100 + 7, w.call(t, "compare", other));
            var s = one("staticField");
            MixinTestSupport.eq("static field read", 51, s.call(s.newInstance(), "readLimit"));
            var g = one("guardHp");
            Object gt = g.newInstance();
            g.call(gt, "setHp", -5);
            MixinTestSupport.eq("field put condition false", 20, g.get(gt, "hp"));
            g.call(gt, "setHp", 8);
            MixinTestSupport.eq("field put condition true", 8, g.get(gt, "hp"));
            return null;
        });
        MixinTestSupport.run("operators and locals", () -> {
            var w = one("product");
            MixinTestSupport.eq("locals by ordinal", 1015, w.call(w.newInstance(), "calc", 3, 4));
            var sw = one("productSwapped");
            MixinTestSupport.eq("swapped locals do not match", 15, sw.call(sw.newInstance(), "calc", 3, 4));
            var li = one("localByIndex");
            MixinTestSupport.eq("local by index", 3 * (4 + 7) + 3, li.call(li.newInstance(), "calc", 3, 4));
            var s = one("sum");
            MixinTestSupport.eq("captured addition", 30, s.call(s.newInstance(), "calc", 3, 4));
            var wide = one("wideProduct");
            MixinTestSupport.eq("double multiplication behind a conversion", 8L, wide.call(wide.newInstance(), "wide", 3L, 2.5));
            var m = one("wrapMul");
            MixinTestSupport.eq("wrapoperation on an arithmetic operator", 18, m.call(m.newInstance(), "calc", 3, 4));
            return null;
        });
        MixinTestSupport.run("types and arrays", () -> {
            var n = one("newBuilder");
            MixinTestSupport.eq("new expression", "q!", String.valueOf(n.call(n.newInstance(), "make", "q")));
            var i = one("instance");
            MixinTestSupport.eq("instanceof true flipped", false, i.call(i.newInstance(), "check", "x"));
            MixinTestSupport.eq("instanceof false flipped", true, i.call(i.newInstance(), "check", 5));
            var c = one("castValue");
            MixinTestSupport.eq("cast", "x$", c.call(c.newInstance(), "cast", "x"));
            var a = one("arrays");
            MixinTestSupport.eq("array load and length", 2 * 100 + 3, a.call(a.newInstance(), "arr", new int[]{1, 2, 3}, 1));
            return null;
        });
        MixinTestSupport.run("conditions and ordinals", () -> {
            var w = one("comparison");
            MixinTestSupport.eq("captured operand of a comparison, long", "long", w.call(w.newInstance(), "branchy", "abcd"));
            MixinTestSupport.eq("captured operand of a comparison, flipped", "long", w.call(w.newInstance(), "branchy", "ab"));
            var e = one("either");
            MixinTestSupport.eq("both branches of a conditional", "A#", e.call(e.newInstance(), "either", true, "a", "b"));
            MixinTestSupport.eq("other branch", "B#", e.call(e.newInstance(), "either", false, "a", "b"));
            var s = one("secondShout");
            MixinTestSupport.eq("ordinal on expression sites", "AAA#", s.call(s.newInstance(), "twice", "a"));
            var a = one("secondAct");
            Object t = a.newInstance();
            a.call(t, "doAct", "a");
            MixinTestSupport.eq("wrapwithcondition on the second call", "a", String.valueOf(a.get(t, "log")));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
