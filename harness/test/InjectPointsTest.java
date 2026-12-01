import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

public class InjectPointsTest {
    static final String TARGET = """
            package demo;

            public class Target {
                public static StringBuilder log = new StringBuilder();

                public static void log(String s) {
                    log.append(s).append(' ');
                }

                public static String take() {
                    String s = log.toString().trim();
                    log.setLength(0);
                    return s;
                }

                int field;
                static int sfield;

                String helper(String tag) {
                    log("helper:" + tag);
                    return tag;
                }

                static int twice(int x) {
                    log("twice");
                    return x * 2;
                }

                public int body(int a) {
                    log("start");
                    String s = helper("a");
                    field = a;
                    int t = twice(a);
                    log("mid");
                    String u = helper("b");
                    sfield = field + t;
                    if (a > 3) {
                        log("big");
                    }
                    StringBuilder sb = new StringBuilder("x");
                    String c = "needle";
                    log(c + u + s + sb);
                    return a;
                }

                public void cached() {
                    if (field == 0) {
                        field = twice(3);
                    }
                    log("end");
                }

                public void shifts() {
                    log("a");
                    int x = 1;
                    log("b");
                    x = x + 2;
                    log("c");
                }

                public int thrower(int x) {
                    log("t0");
                    if (x < 0) {
                        throw new IllegalStateException("neg");
                    }
                    Object o = null;
                    log("t1");
                    if (x == 0) {
                        throw new IllegalArgumentException("zero");
                    }
                    return x;
                }
            }
            """;

    static final String HEADER = """
            package demo;

            import org.spongepowered.asm.mixin.Mixin;
            import org.spongepowered.asm.mixin.injection.At;
            import org.spongepowered.asm.mixin.injection.Slice;
            import org.spongepowered.asm.mixin.injection.Inject;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
            import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

            @Mixin(Target.class)
            public class TargetMixin {
            """;

    static final String HELPER_A = "Ldemo/Target;helper(Ljava/lang/String;)Ljava/lang/String;";

    static int handlerCount;

    static String handler(String method, String atAndMore, String tag) {
        String type = method.equals("body") || method.equals("thrower") ? "CallbackInfoReturnable<Integer>" : "CallbackInfo";
        return "    @Inject(method = \"" + method + "\", " + atAndMore + ")\n"
                + "    private static void h" + (handlerCount++) + "(" + type + " ci) { Target.log(\"" + tag + "\"); }\n";
    }

    static String trace(String handlers, String call) throws Exception {
        String mixin = HEADER + handlers + "}\n";
        var w = InjectKitTest.weave(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", mixin), "demo.Target", "demo.TargetMixin");
        Object inst = w.newInstance();
        w.invokeStatic("take");
        switch (call) {
            case "body" -> w.call(inst, "body", 5);
            case "body2" -> w.call(inst, "body", 2);
            case "shifts" -> w.call(inst, "shifts");
            case "cached" -> {
                w.call(inst, "cached");
                w.call(inst, "cached");
            }
            case "thrower" -> w.call(inst, "thrower", 5);
            case "thrower0" -> {
                try {
                    w.call(inst, "thrower", 0);
                } catch (IllegalArgumentException expected) {
                }
            }
            case "thrower-1" -> {
                try {
                    w.call(inst, "thrower", -1);
                } catch (IllegalStateException expected) {
                }
            }
            default -> throw new IllegalArgumentException(call);
        }
        return (String) w.invokeStatic("take");
    }

    static void eqTrace(String name, String expected, String handlers, String call) {
        MixinTestSupport.run(name, () -> {
            MixinTestSupport.eq(name, expected, trace(handlers, call));
            return null;
        });
    }

    static final String PLAIN = "start helper:a twice mid helper:b big needlebax";

    public static void main(String[] args) throws Exception {
        eqTrace("no mixin handlers change nothing", PLAIN, handler("body", "at = @At(\"HEAD\"), cancellable = false", "H").replace("Target.log(\"H\")", ""), "body");
        eqTrace("HEAD", "H " + PLAIN, handler("body", "at = @At(\"HEAD\")", "H"), "body");
        eqTrace("RETURN", PLAIN + " R", handler("body", "at = @At(\"RETURN\")", "R"), "body");
        eqTrace("TAIL", PLAIN + " T", handler("body", "at = @At(\"TAIL\")", "T"), "body");
        eqTrace("INVOKE full selector all matches", "start I helper:a twice mid I helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\")", "I"), "body");
        eqTrace("INVOKE ordinal 1", "start helper:a twice mid I helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\", ordinal = 1)", "I"), "body");
        eqTrace("INVOKE owner dot name form", "start I helper:a twice mid I helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"demo.Target.helper(Ljava/lang/String;)Ljava/lang/String;\")", "I"), "body");
        eqTrace("INVOKE name and descriptor form", "start I helper:a twice mid I helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"helper(Ljava/lang/String;)Ljava/lang/String;\")", "I"), "body");
        eqTrace("INVOKE name only form", "start I helper:a twice mid I helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"helper\")", "I"), "body");
        eqTrace("INVOKE static target", "start helper:a I twice mid helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"Ldemo/Target;twice(I)I\")", "I"), "body");
        eqTrace("INVOKE with opcode filter keeps matching", "start helper:a I twice mid helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE\", target = \"twice\", opcode = 184)", "I"), "body");
        eqTrace("INVOKE with wrong opcode matches nothing", PLAIN,
                handler("body", "at = @At(value = \"INVOKE\", target = \"twice\", opcode = 182), require = 0", "I"), "body");
        eqTrace("INVOKE_ASSIGN", "start helper:a A twice A mid helper:b A big needlebax",
                handler("body", "at = @At(value = \"INVOKE_ASSIGN\", target = \"" + HELPER_A + "\")", "A")
                        + handler("body", "at = @At(value = \"INVOKE_ASSIGN\", target = \"Ldemo/Target;twice(I)I\")", "A"), "body");
        eqTrace("INVOKE_ASSIGN ordinal 1", "start helper:a twice mid helper:b A big needlebax",
                handler("body", "at = @At(value = \"INVOKE_ASSIGN\", target = \"" + HELPER_A + "\", ordinal = 1)", "A"), "body");
        eqTrace("INVOKE_ASSIGN with the result going to a field", "twice A end end",
                handler("cached", "at = @At(value = \"INVOKE_ASSIGN\", target = \"Ldemo/Target;twice(I)I\")", "A"), "cached");
        eqTrace("INVOKE_ASSIGN shifted past a field store stays on that branch", "twice A end end",
                handler("cached", "at = @At(value = \"INVOKE_ASSIGN\", target = \"Ldemo/Target;twice(I)I\", shift = At.Shift.AFTER)", "A"), "cached");
        eqTrace("INVOKE_ASSIGN skips void calls", PLAIN,
                handler("body", "at = @At(value = \"INVOKE_ASSIGN\", target = \"log\"), require = 0", "A"), "body");
        eqTrace("INVOKE_STRING ldc", "start helper:a twice S mid helper:b big needlebax",
                handler("body", "at = @At(value = \"INVOKE_STRING\", target = \"Ldemo/Target;log(Ljava/lang/String;)V\", args = \"ldc=mid\")", "S"), "body");
        eqTrace("INVOKE_STRING class arg", "start helper:a twice mid helper:b S big needlebax",
                handler("body", "at = @At(value = \"INVOKE_STRING\", target = \"log\", args = {\"class=big\"})", "S"), "body");
        eqTrace("FIELD putfield by opcode", "start helper:a F twice mid helper:b big needlebax",
                handler("body", "at = @At(value = \"FIELD\", target = \"Ldemo/Target;field:I\", opcode = 181)", "F"), "body");
        eqTrace("FIELD getfield by args", "start helper:a twice mid helper:b G big needlebax",
                handler("body", "at = @At(value = \"FIELD\", target = \"Ldemo/Target;field:I\", args = \"opcode=GETFIELD\")", "G"), "body");
        eqTrace("FIELD putstatic", "start helper:a twice mid helper:b P big needlebax",
                handler("body", "at = @At(value = \"FIELD\", target = \"Ldemo/Target;sfield:I\", opcode = 179)", "P"), "body");
        eqTrace("FIELD without opcode matches every access", "start helper:a F twice mid helper:b F big needlebax",
                handler("body", "at = @At(value = \"FIELD\", target = \"Ldemo/Target;field:I\")", "F"), "body");
        eqTrace("FIELD owner dot form", "start helper:a twice mid helper:b G big needlebax",
                handler("body", "at = @At(value = \"FIELD\", target = \"demo.Target.sfield:I\", opcode = 179), require = 0", "G"), "body");
        eqTrace("NEW by class", "start helper:a twice mid helper:b big N needlebax",
                handler("body", "at = @At(value = \"NEW\", target = \"java/lang/StringBuilder\")", "N"), "body");
        eqTrace("NEW by descriptor class", "start helper:a twice mid helper:b big N needlebax",
                handler("body", "at = @At(value = \"NEW\", target = \"Ljava/lang/StringBuilder;\")", "N"), "body");
        eqTrace("NEW by constructor descriptor", "start helper:a twice mid helper:b big N needlebax",
                handler("body", "at = @At(value = \"NEW\", target = \"(Ljava/lang/String;)Ljava/lang/StringBuilder;\")", "N"), "body");
        eqTrace("NEW with other constructor matches nothing", PLAIN,
                handler("body", "at = @At(value = \"NEW\", target = \"()Ljava/lang/StringBuilder;\"), require = 0", "N"), "body");
        eqTrace("JUMP any", "start helper:a twice mid helper:b J big needlebax",
                handler("body", "at = @At(\"JUMP\")", "J"), "body");
        eqTrace("JUMP opcode", "start helper:a twice mid helper:b J big needlebax",
                handler("body", "at = @At(value = \"JUMP\", opcode = 164)", "J"), "body");
        eqTrace("JUMP other opcode matches nothing", PLAIN,
                handler("body", "at = @At(value = \"JUMP\", opcode = 153), require = 0", "J"), "body");
        eqTrace("LOAD aload ordinal 0", "start L helper:a twice mid helper:b big needlebax",
                handler("body", "at = @At(value = \"LOAD\", opcode = 25, ordinal = 0)", "L"), "body");
        eqTrace("STORE ordinal 1 fires after the store", "start helper:a twice ST mid helper:b big needlebax",
                handler("body", "at = @At(value = \"STORE\", ordinal = 1)", "ST"), "body");
        eqTrace("STORE with istore opcode", "start helper:a twice ST mid helper:b big needlebax",
                handler("body", "at = @At(value = \"STORE\", opcode = 54)", "ST"), "body");
        eqTrace("CONSTANT stringValue", "start helper:a twice mid helper:b big C needlebax",
                handler("body", "at = @At(value = \"CONSTANT\", args = \"stringValue=needle\")", "C"), "body");
        eqTrace("CONSTANT intValue", "start helper:a twice mid helper:b C big needlebax",
                handler("body", "at = @At(value = \"CONSTANT\", args = \"intValue=3\")", "C"), "body");
        eqTrace("CONSTANT nullValue", "t0 NUL t1", handlerOn("thrower", "at = @At(value = \"CONSTANT\", args = \"nullValue=true\")", "NUL"), "thrower");
        eqTrace("CONSTANT expandZeroConditions", "t0 Z t1", handlerOn("thrower", "at = @At(value = \"CONSTANT\", args = {\"intValue=0\", \"expandZeroConditions=LESS_THAN_ZERO\"})", "Z"), "thrower");
        eqTrace("THROW", "t0 t1 TH", handlerOn("thrower", "at = @At(\"THROW\"), cancellable = false", "TH"), "thrower0");
        eqTrace("THROW ordinal 0", "t0 TH", handlerOn("thrower", "at = @At(value = \"THROW\", ordinal = 0)", "TH"), "thrower-1");
        eqTrace("shift AFTER", "a H b c", handler("shifts", "at = @At(value = \"INVOKE\", target = \"log\", ordinal = 0, shift = At.Shift.AFTER)", "H"), "shifts");
        eqTrace("shift BY 4 stays before second log", "a H b c", handler("shifts", "at = @At(value = \"INVOKE\", target = \"log\", ordinal = 0, shift = At.Shift.BY, by = 4)", "H"), "shifts");
        eqTrace("shift BY 5 moves past second log", "a b H c", handler("shifts", "at = @At(value = \"INVOKE\", target = \"log\", ordinal = 0, shift = At.Shift.BY, by = 5)", "H"), "shifts");
        eqTrace("shift BEFORE", "H a b c", handler("shifts", "at = @At(value = \"INVOKE\", target = \"log\", ordinal = 0, shift = At.Shift.BEFORE)", "H"), "shifts");
        eqTrace("several at in one inject all apply", "H a b c H", handler("shifts", "at = {@At(\"HEAD\"), @At(\"RETURN\")}", "H"), "shifts");
        eqTrace("slice restricts INVOKE matches", "start helper:a twice mid I helper:b big needlebax",
                handler("body", "slice = @Slice(from = @At(value = \"INVOKE\", target = \"Ldemo/Target;twice(I)I\"), to = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\", ordinal = 1)), "
                        + "at = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\")", "I"), "body");
        eqTrace("slice to excludes later matches", "start I helper:a twice mid helper:b big needlebax",
                handler("body", "slice = @Slice(to = @At(value = \"INVOKE\", target = \"Ldemo/Target;twice(I)I\")), "
                        + "at = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\")", "I"), "body");
        eqTrace("slice from makes HEAD start inside the method", "start helper:a twice H mid helper:b big needlebax",
                handler("body", "slice = @Slice(from = @At(value = \"INVOKE\", target = \"log\", ordinal = 1)), at = @At(\"HEAD\")", "H").replace("H mid", "H mid"), "body");
        unit();
        System.exit(MixinTestSupport.finish());
    }

    static String handlerOn(String method, String atAndMore, String tag) {
        return handler(method, atAndMore, tag);
    }

    static void unit() {
        MixinTestSupport.run("unit positions", () -> {
            String mixin = HEADER + handler("body", "at = @At(value = \"INVOKE\", target = \"" + HELPER_A + "\")", "I") + "}\n";
            var out = InjectKitTest.compile(MixinTestSupport.sources("demo.Target", TARGET, "demo.TargetMixin", mixin), false);
            var targetModel = ClassFile.of().parse(Files.readAllBytes(out.resolve("demo/Target.class")));
            var info = MixinSpec.parse("t", Files.readAllBytes(out.resolve("demo/TargetMixin.class")));
            info.order = 0;
            var ctx = new WeaveContext(ClassFile.of(), targetModel, List.of(info), InjectPointsTest.class.getClassLoader(), System.err);
            MethodModel body = targetModel.methods().stream().filter(m -> m.methodName().equalsString("body")).findFirst().get();
            var tm = new MixinSpec.TargetMethod(ctx.targetDesc, body, false, body.methodTypeSymbol(), "body");
            List<CodeElement> els = body.code().get().elementList();
            var h = info.handlers.get(0);
            List<Integer> pos = InjectionPoints.find(ctx, h, tm, body.code().get(), h.ats().get(0));
            MixinTestSupport.eq("two helper invokes found", 2, pos.size());
            MixinTestSupport.check("positions point at invokes", els.get(pos.get(0)) instanceof InvokeInstruction i && i.name().equalsString("helper"));
            var after = new MixinSpec.At("", "INVOKE", HELPER_A, 0, "AFTER", 0, -1, List.of());
            int p = InjectionPoints.find(ctx, h, tm, body.code().get(), after).get(0);
            MixinTestSupport.eq("AFTER points right after the invoke", pos.get(0) + 1, p);
            var before = new MixinSpec.At("", "INVOKE", HELPER_A, 0, "BEFORE", 0, -1, List.of());
            int b = InjectionPoints.find(ctx, h, tm, body.code().get(), before).get(0);
            MixinTestSupport.check("BEFORE moves one instruction back", els.get(b) instanceof Instruction && b < pos.get(0));
            var bad = new MixinSpec.At("", "NOPE", "", -1, "NONE", 0, -1, List.of());
            String err = InjectKitTest.error(() -> InjectionPoints.find(ctx, h, tm, body.code().get(), bad));
            MixinTestSupport.check("unknown point is a clear error", err != null && err.contains("unsupported injection point 'NOPE'"));
            var noTarget = new MixinSpec.At("", "INVOKE", "", -1, "NONE", 0, -1, List.of());
            String err2 = InjectKitTest.error(() -> InjectionPoints.find(ctx, h, tm, body.code().get(), noTarget));
            MixinTestSupport.check("INVOKE without target is a clear error", err2 != null && err2.contains("requires a target"));
            return null;
        });
        MixinTestSupport.run("selector parsing", () -> {
            var m = InjectionPoints.Member.parse("Lnet/x/Foo;bar(I)V", false);
            MixinTestSupport.eq("owner form", "net/x/Foo|bar|(I)V", m.owner() + "|" + m.name() + "|" + m.desc());
            var d = InjectionPoints.Member.parse("net.x.Foo.bar(I)V", false);
            MixinTestSupport.eq("dotted form", "net/x/Foo|bar|(I)V", d.owner() + "|" + d.name() + "|" + d.desc());
            var n = InjectionPoints.Member.parse("bar", false);
            MixinTestSupport.eq("name only", "null|bar|null", n.owner() + "|" + n.name() + "|" + n.desc());
            var f = InjectionPoints.Member.parse("Lnet/x/Foo;fld:Ljava/lang/String;", true);
            MixinTestSupport.eq("field form", "net/x/Foo|fld|Ljava/lang/String;", f.owner() + "|" + f.name() + "|" + f.desc());
            var l = InjectionPoints.Member.parse("Lambda$x(I)V", false);
            MixinTestSupport.eq("name starting with L", "null|Lambda$x|(I)V", l.owner() + "|" + l.name() + "|" + l.desc());
            return null;
        });
    }
}
