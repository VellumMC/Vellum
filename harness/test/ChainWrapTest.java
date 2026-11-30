import java.util.LinkedHashMap;
import java.util.Map;

public class ChainWrapTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public StringBuilder log = new StringBuilder();
                public int hp = 10;
                public String tag = "t";

                public static String shout(String s) {
                    return s.toUpperCase();
                }

                public String run(String s) {
                    return shout(s) + "!";
                }

                public static String runStatic(String s) {
                    return shout(s);
                }

                public static double mix(long a, double b) {
                    return a + b;
                }

                public double compute(long a, double b) {
                    return mix(a, b) * 2;
                }

                public StringBuilder make(String s) {
                    return new StringBuilder(s);
                }

                public int readHp() {
                    return hp;
                }

                void act(String s) {
                    log.append(s);
                }

                public void doAct(String s) {
                    act(s);
                }

                public String wrapped(String a, int b) {
                    return a + b;
                }

                public static int staticWrapped(int x) {
                    return x + 1;
                }

                public long wideWrapped(long a, double b) {
                    return a + (long) b;
                }

                public String modValue(String s) {
                    return shout(s).trim();
                }

                public int plain(int x) {
                    return x * 2;
                }

                public void voidWrapped(String s) {
                    log.append("[body:").append(s).append("]");
                }
            }
            """;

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
                import org.spongepowered.asm.mixin.Shadow;
                import org.spongepowered.asm.mixin.injection.At;

                @Mixin(value = Target.class, priority = PRIORITY)
                public class NAME {
                @Shadow public StringBuilder log;
                @Shadow public String tag;
                BODY
                }
                """.replace("PRIORITY", String.valueOf(priority)).replace("NAME", name).replace("BODY", body.replace("X", name.substring(0, 1)));
    }

    static final String SHOUT = "At(value = \"INVOKE\", target = \"Ldemo/Target;shout(Ljava/lang/String;)Ljava/lang/String;\")";

    static final String WRAP_SHOUT = """
            @WrapOperation(method = {"run", "runStatic"}, at = @SHOUT)
            private static String wrap(String s, Operation<String> original) {
                return original.call(s + "X") + "[X]";
            }
            """.replace("@SHOUT", "@" + SHOUT);

    static Map<String, String> sources(Object... nameBodyPriority) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("demo.Target", TARGET);
        for (int i = 0; i < nameBodyPriority.length; i += 3) {
            String name = (String) nameBodyPriority[i];
            m.put("demo." + name, mixin(name, (Integer) nameBodyPriority[i + 1], (String) nameBodyPriority[i + 2]));
        }
        return m;
    }

    static MixinTestSupport.Woven weave(Object... nameBodyPriority) throws Exception {
        String[] names = new String[nameBodyPriority.length / 3];
        for (int i = 0; i < names.length; i++) {
            names[i] = "demo." + nameBodyPriority[i * 3];
        }
        return MixinTestSupport.weave(sources(nameBodyPriority), "demo.Target", names);
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("wrapoperation chain of two by priority", () -> {
            var w = weave("Alpha", 500, WRAP_SHOUT, "Beta", 1000, WRAP_SHOUT);
            MixinTestSupport.eq("lowest precedence is outermost", "HIBA[A][B]!", w.call(w.newInstance(), "run", "hi"));
            MixinTestSupport.eq("static target", "HIBA[A][B]", w.invokeStatic("runStatic", "hi"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain registration order beats nothing at equal priority", () -> {
            var w = weave("Alpha", 1000, WRAP_SHOUT, "Beta", 1000, WRAP_SHOUT);
            MixinTestSupport.eq("later registration is outermost", "HIBA[A][B]!", w.call(w.newInstance(), "run", "hi"));
            var w2 = weave("Beta", 1000, WRAP_SHOUT, "Alpha", 1000, WRAP_SHOUT);
            MixinTestSupport.eq("registration order flipped", "HIAB[B][A]!", w2.call(w2.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain of three, priorities out of registration order", () -> {
            var w = weave("Gamma", 3000, WRAP_SHOUT, "Alpha", 100, WRAP_SHOUT, "Beta", 2000, WRAP_SHOUT);
            MixinTestSupport.eq("three handlers", "HIGBA[A][B][G]!", w.call(w.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain where inner handler does not call original", () -> {
            String skip = """
                    @WrapOperation(method = "run", at = @SHOUT)
                    private static String wrap(String s, Operation<String> original) {
                        return "skipped";
                    }
                    """.replace("@SHOUT", "@" + SHOUT);
            var w = weave("Alpha", 500, skip, "Beta", 1000, WRAP_SHOUT);
            MixinTestSupport.eq("inner replaces original", "skipped[B]!", w.call(w.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain with instance handlers and target arguments", () -> {
            String inst = """
                    @WrapOperation(method = "run", at = @SHOUT)
                    private String wrap(String s, Operation<String> original, String targetArg) {
                        return original.call(s + "X") + "[" + tag + targetArg + "]";
                    }
                    """.replace("@SHOUT", "@" + SHOUT);
            var w = weave("Alpha", 500, inst, "Beta", 1000, inst, "Gamma", 1500, WRAP_SHOUT);
            MixinTestSupport.eq("this and target arguments in links", "HIGBA[thi][thi][G]!", w.call(w.newInstance(), "run", "hi"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain with long and double", () -> {
            String wide = """
                    @WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Ldemo/Target;mix(JD)D"))
                    private static double wrap(long a, double b, Operation<Double> original) {
                        return original.call(a + 1L, b * 2.0) + 0.5;
                    }
                    """;
            var w = weave("Alpha", 500, wide, "Beta", 1000, wide);
            MixinTestSupport.eq("wide operands", (((3L + 1L + 1L) + ((4.0 * 2.0 * 2.0))) + 0.5 + 0.5) * 2, w.call(w.newInstance(), "compute", 3L, 4.0));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain on new and field", () -> {
            String make = """
                    @WrapOperation(method = "make", at = @At(value = "NEW", target = "java/lang/StringBuilder"))
                    private static StringBuilder wrap(String s, Operation<StringBuilder> original) {
                        return original.call(s + "X");
                    }

                    @WrapOperation(method = "readHp", at = @At(value = "FIELD", target = "Ldemo/Target;hp:I", opcode = 180))
                    private static int hp(Target t, Operation<Integer> original) {
                        return original.call(t) * 2;
                    }
                    """;
            var w = weave("Alpha", 500, make, "Beta", 1000, make);
            MixinTestSupport.eq("new chain", "qBA", String.valueOf(w.call(w.newInstance(), "make", "q")));
            MixinTestSupport.eq("field chain", 40, w.call(w.newInstance(), "readHp"));
            return null;
        });
        MixinTestSupport.run("wrapoperation chain on void operation", () -> {
            String act = """
                    @WrapOperation(method = "doAct", at = @At(value = "INVOKE", target = "Ldemo/Target;act(Ljava/lang/String;)V"))
                    private static void wrap(Target t, String s, Operation<Void> original) {
                        original.call(t, s + "X");
                    }
                    """;
            var w = weave("Alpha", 500, act, "Beta", 1000, act, "Gamma", 1500, act);
            Object t = w.newInstance();
            w.call(t, "doAct", "a");
            MixinTestSupport.eq("void chain", "aGBA", String.valueOf(w.get(t, "log")));
            return null;
        });
        MixinTestSupport.run("wrapmethod chain", () -> {
            String wm = """
                    @WrapMethod(method = "wrapped")
                    private String wrap(String a, int b, Operation<String> original) {
                        return "X(" + original.call(a + "X", b + 1) + ")";
                    }
                    """;
            String ws = """
                    @WrapMethod(method = "staticWrapped")
                    private static int wrap(int x, Operation<Integer> original) {
                        return original.call(x * 2) + 1;
                    }
                    """;
            String ww = """
                    @WrapMethod(method = "wideWrapped")
                    private long wrap(long a, double b, Operation<Long> original) {
                        return original.call(a * 2, b + 1.0) * 3;
                    }
                    """;
            String vw = """
                    @WrapMethod(method = "voidWrapped")
                    private void wrap(String s, Operation<Void> original) {
                        log.append("<X>");
                        original.call(s + "X");
                    }
                    """;
            var w = weave("Alpha", 500, wm + ws + ww + vw, "Beta", 1000, wm + ws + ww + vw, "Gamma", 1500, wm + ws + ww + vw);
            Object t = w.newInstance();
            MixinTestSupport.eq("instance chain", "G(B(A(sGBA" + (5 + 3) + ")))", w.call(t, "wrapped", "s", 5));
            MixinTestSupport.eq("static chain", 28, w.invokeStatic("staticWrapped", 3));
            MixinTestSupport.eq("wide chain", 3L * 3L * 3L * (5L * 8L + (long) (2.0 + 3.0)), w.call(t, "wideWrapped", 5L, 2.0));
            w.call(t, "voidWrapped", "v");
            MixinTestSupport.eq("void chain", "<G><B><A>[body:vGBA]", String.valueOf(w.get(t, "log")));
            return null;
        });
        MixinTestSupport.run("wrapwithcondition needs every condition", () -> {
            String cond = """
                    @WrapWithCondition(method = "doAct", at = @At(value = "INVOKE", target = "Ldemo/Target;act(Ljava/lang/String;)V"))
                    private static boolean allow(Target t, String s) {
                        t.log.append("?X");
                        return !s.contains("X");
                    }
                    """;
            var w = weave("Alpha", 500, cond.replace("!s.contains(\"X\")", "!s.equals(\"no\")"), "Beta", 1000, cond.replace("!s.contains(\"X\")", "!s.equals(\"never\")"));
            Object t = w.newInstance();
            w.call(t, "doAct", "yes");
            MixinTestSupport.eq("both pass", "?B?Ayes", String.valueOf(w.get(t, "log")));
            Object t2 = w.newInstance();
            w.call(t2, "doAct", "no");
            MixinTestSupport.eq("inner fails", "?B?A", String.valueOf(w.get(t2, "log")));
            Object t3 = w.newInstance();
            w.call(t3, "doAct", "never");
            MixinTestSupport.eq("outer fails and inner is not asked", "?B", String.valueOf(w.get(t3, "log")));
            return null;
        });
        MixinTestSupport.run("modifyexpressionvalue and modifyreturnvalue stack in priority order", () -> {
            String mod = """
                    @ModifyExpressionValue(method = "modValue", at = @SHOUT)
                    private static String mev(String v) {
                        return v + "X";
                    }

                    @ModifyReturnValue(method = "plain", at = @At("RETURN"))
                    private static int mrv(int v) {
                        return v * 10 + (X_DIGIT);
                    }
                    """.replace("@SHOUT", "@" + SHOUT);
            var w = weave("Alpha", 500, mod.replace("X_DIGIT", "1"), "Beta", 1000, mod.replace("X_DIGIT", "2"), "Gamma", 1500, mod.replace("X_DIGIT", "3"));
            Object t = w.newInstance();
            MixinTestSupport.eq("expression value order", "HIABG", w.call(t, "modValue", "hi"));
            MixinTestSupport.eq("return value order", ((4 * 10 + 1) * 10 + 2) * 10 + 3, w.call(t, "plain", 2));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
