import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;

final class InjectKind implements InjectionKind {
    static final ClassDesc CI = ClassDesc.of("org.spongepowered.asm.mixin.injection.callback.CallbackInfo");
    static final ClassDesc CIR = ClassDesc.of("org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable");
    static final String GROUP = "Lorg/spongepowered/asm/mixin/injection/Group;";
    static final String COERCE = "Lorg/spongepowered/asm/mixin/injection/Coerce;";
    static final String SUGAR_COERCE = "Lcom/llamalad7/mixinextras/sugar/Coerce;";
    static final ClassDesc ERROR = ClassDesc.of("java.lang.Error");

    private static final Map<WeaveContext, Tally> TALLIES = Collections.synchronizedMap(new WeakHashMap<>());

    static final class Tally {
        final Map<MixinSpec.Handler, int[]> counts = new IdentityHashMap<>();
        final Map<MixinSpec.Handler, String> hints = new IdentityHashMap<>();

        void add(MixinSpec.Handler h) {
            counts.computeIfAbsent(h, k -> new int[1])[0]++;
        }

        int count(MixinSpec.Handler h) {
            int[] c = counts.get(h);
            return c == null ? 0 : c[0];
        }
    }

    static Tally tally(WeaveContext ctx) {
        return TALLIES.computeIfAbsent(ctx, k -> new Tally());
    }

    static void verify(WeaveContext ctx, List<MixinSpec.Handler> handlers) {
        Tally t = TALLIES.remove(ctx);
        if (t == null) {
            t = new Tally();
        }
        Map<String, List<MixinSpec.Handler>> groups = new LinkedHashMap<>();
        for (MixinSpec.Handler h : handlers) {
            Annotation g = MixinSpec.find(h.method(), GROUP);
            if (g != null) {
                String name = MixinSpec.string(MixinSpec.element(g, "name"), "");
                groups.computeIfAbsent(System.identityHashCode(h.mixin()) + ":" + (name.isEmpty() ? "default" : name), k -> new ArrayList<>()).add(h);
                continue;
            }
            int found = t.count(h);
            int require = MixinSpec.integer(MixinSpec.element(h.raw(), "require"), -1);
            int expect = MixinSpec.integer(MixinSpec.element(h.raw(), "expect"), -1);
            int allow = MixinSpec.integer(MixinSpec.element(h.raw(), "allow"), -1);
            int min = require >= 0 ? require : h.mixin().defaultRequire;
            if (found < min) {
                throw ctx.error(h, "required " + min + " injection(s) but made " + found + (require < 0 ? " (default require)" : " (require)")
                        + (t.hints.containsKey(h) ? "; " + t.hints.get(h) : ""));
            }
            int wanted = expect >= 0 ? expect : 1;
            if (found < wanted) {
                ctx.log.println("  mixin: warning, " + h.mixin().simpleName() + "#" + h.method().methodName().stringValue() + " expected " + wanted
                        + " injection(s) in " + MixinSpec.className(ctx.targetDesc) + " but made " + found);
            }
            if (allow >= 0 && found > allow) {
                throw ctx.error(h, "allowed at most " + allow + " injection(s) but made " + found + " (allow)");
            }
        }
        for (Map.Entry<String, List<MixinSpec.Handler>> e : groups.entrySet()) {
            List<MixinSpec.Handler> members = e.getValue();
            Annotation g = MixinSpec.find(members.get(0).method(), GROUP);
            if (spansOtherKinds(ctx, members, handlers)) {
                continue;
            }
            int min = -1;
            int max = -1;
            for (MixinSpec.Handler m : members) {
                Annotation a = MixinSpec.find(m.method(), GROUP);
                min = Math.max(min, MixinSpec.integer(MixinSpec.element(a, "min"), -1));
                int mx = MixinSpec.integer(MixinSpec.element(a, "max"), -1);
                if (mx >= 0) {
                    max = max < 0 ? mx : Math.min(max, mx);
                }
            }
            int total = 0;
            for (MixinSpec.Handler m : members) {
                total += t.count(m);
            }
            String name = MixinSpec.string(MixinSpec.element(g, "name"), "");
            String label = "group '" + (name.isEmpty() ? "default" : name) + "'";
            int required = min < 0 ? members.size() : min;
            if (total < required) {
                throw ctx.error(members.get(0), label + " required " + required + " injection(s) but made " + total + " (min)");
            }
            if (max >= 0 && total > max) {
                throw ctx.error(members.get(0), label + " allowed at most " + max + " injection(s) but made " + total + " (max)");
            }
        }
    }

    private static boolean spansOtherKinds(WeaveContext ctx, List<MixinSpec.Handler> members, List<MixinSpec.Handler> pass) {
        MixinSpec.MixinInfo mixin = members.get(0).mixin();
        String name = MixinSpec.string(MixinSpec.element(MixinSpec.find(members.get(0).method(), GROUP), "name"), "");
        for (MixinSpec.Handler h : mixin.handlers) {
            Annotation g = MixinSpec.find(h.method(), GROUP);
            if (g != null && name.equals(MixinSpec.string(MixinSpec.element(g, "name"), "")) && !pass.contains(h)) {
                return true;
            }
        }
        return false;
    }

    record Load(int slot, TypeKind kind) {
    }

    record Candidate(String name, boolean isStatic, MethodTypeDesc type, MethodModel method) {
    }

    record Planned(MixinSpec.Handler h, Candidate cand, List<Load> loads, boolean valueOnStack, String failure, Sugar.Plan sugar) {
    }

    @Override
    public int phase() {
        return 9;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.INJECT);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Tally tally = tally(ctx);
        Sugar.Session session = Sugar.session(ctx, target, code);
        int superCall = InjectionPoints.superCallIndex(target, code);
        TreeMap<Integer, List<Planned>> plan = new TreeMap<>();
        for (MixinSpec.Handler h : handlers) {
            LinkedHashSet<Integer> positions = new LinkedHashSet<>();
            for (MixinSpec.At at : h.ats()) {
                positions.addAll(InjectionPoints.find(ctx, h, target, code, at));
            }
            if (positions.isEmpty()) {
                ctx.log.println("  inject " + h.method().methodName().stringValue() + ": no site in " + target.name());
            }
            for (int pos : positions) {
                Planned p;
                try {
                    p = plan(ctx, h, target, els, session, pos, superCall);
                } catch (MixinSpec.MixinError e) {
                    if (h.selectors().size() < 2) {
                        throw e;
                    }
                    ctx.log.println("  inject " + h.method().methodName().stringValue() + ": skipped " + target.name() + ": " + e.getMessage());
                    continue;
                }
                if (p != null) {
                    plan.computeIfAbsent(pos, k -> new ArrayList<>()).add(p);
                    tally.add(h);
                }
            }
        }
        if (plan.isEmpty()) {
            return null;
        }
        int[] index = {0};
        return session.wrap((cb, ce) -> {
            List<Planned> here = plan.get(index[0]++);
            if (here != null) {
                for (Planned p : here) {
                    emit(cb, ctx, target, p);
                }
            }
            cb.with(ce);
        });
    }

    private static Planned plan(WeaveContext ctx, MixinSpec.Handler h, MixinSpec.TargetMethod target, List<CodeElement> els,
                                Sugar.Session session, int pos, int superCall) {
        boolean returnsValue = !target.type().returnType().equals(ConstantDescs.CD_void);
        boolean valueOnStack = false;
        for (int i = pos; i < els.size(); i++) {
            if (els.get(i) instanceof Instruction) {
                valueOnStack = returnsValue && els.get(i) instanceof ReturnInstruction;
                break;
            }
        }
        String mode = MixinSpec.enumName(MixinSpec.element(h.raw(), "locals"), "NO_CAPTURE");
        List<Candidate> candidates = new ArrayList<>();
        candidates.add(new Candidate(h.newName(), h.isStatic(), h.method().methodTypeSymbol(), h.method()));
        for (MethodModel m : h.mixin().model.methods()) {
            if (m != h.method() && m.methodName().equals(h.method().methodName()) && MixinSpec.find(m, MixinSpec.SURROGATE) != null) {
                candidates.add(new Candidate(m.methodName().stringValue(), m.flags().has(AccessFlag.STATIC), m.methodTypeSymbol(), m));
            }
        }
        String firstReason = null;
        boolean firstLocalsIssue = false;
        for (int c = 0; c < candidates.size(); c++) {
            Candidate cand = candidates.get(c);
            if (!cand.isStatic()) {
                if (target.isStatic()) {
                    throw ctx.error(h, "instance handler cannot be injected into the static method " + target.name());
                }
                if (superCall >= 0 && pos <= superCall) {
                    throw ctx.error(h, "instance handler cannot run before the super constructor call in " + target.name());
                }
            }
            String[] reason = new String[1];
            boolean[] localsIssue = new boolean[1];
            List<Load> loads = bind(ctx, cand, target, session, pos, mode, reason, localsIssue);
            if (loads != null) {
                return new Planned(h, cand, loads, valueOnStack, null, session.plan(h, cand.method(), pos));
            }
            if (c == 0) {
                firstReason = reason[0];
                firstLocalsIssue = localsIssue[0];
            }
        }
        if (!firstLocalsIssue) {
            throw ctx.error(h, firstReason);
        }
        switch (mode) {
            case "CAPTURE_FAILEXCEPTION":
                return new Planned(h, candidates.get(0), List.of(), valueOnStack, "Critical injection failure: " + firstReason, null);
            case "CAPTURE_FAILSOFT":
                ctx.log.println("  mixin: warning, skipped " + h.method().methodName().stringValue() + " in " + target.name() + ": " + firstReason);
                return null;
            case "PRINT":
                printLocals(ctx, target, session.locals(), pos);
                return null;
            default:
                throw ctx.error(h, firstReason);
        }
    }

    static void printLocals(WeaveContext ctx, MixinSpec.TargetMethod target, LocalVars lv, int pos) {
        ctx.log.println("  mixin: locals in " + target.name() + " at position " + pos + ":");
        for (LocalVars.Local l : lv.at(pos)) {
            ctx.log.println("    " + l.slot() + " " + (l.name() == null ? "?" : l.name()) + " " + l.type().descriptorString()
                    + (l.arg() ? " (arg)" : ""));
        }
    }

    private static List<Load> bind(WeaveContext ctx, Candidate cand, MixinSpec.TargetMethod target, Sugar.Session session, int pos,
                                   String mode, String[] reason, boolean[] localsIssue) {
        List<ClassDesc> params = cand.type().parameterList().subList(0, Sugar.leading(cand.method()));
        boolean returnsValue = !target.type().returnType().equals(ConstantDescs.CD_void);
        ClassDesc expected = returnsValue ? CIR : CI;
        int ciIndex = params.indexOf(expected);
        if (ciIndex < 0) {
            reason[0] = "handler " + cand.name() + " must take " + expected.displayName() + " because the target "
                    + (returnsValue ? "returns a value" : "returns void");
            return null;
        }
        List<ClassDesc> before = params.subList(0, ciIndex);
        List<ClassDesc> after = params.subList(ciIndex + 1, params.size());
        List<Load> loads = new ArrayList<>();
        List<ClassDesc> targetArgs = target.type().parameterList();
        if (!before.isEmpty()) {
            if (before.size() != targetArgs.size()) {
                reason[0] = "handler parameters before " + expected.displayName() + " must be none or all " + targetArgs.size() + " target arguments";
                return null;
            }
            int slot = target.isStatic() ? 0 : 1;
            for (int i = 0; i < targetArgs.size(); i++) {
                if (!typeOk(ctx, targetArgs.get(i), before.get(i))) {
                    reason[0] = "handler parameter " + i + " is " + before.get(i).displayName() + " but the target argument is "
                            + targetArgs.get(i).displayName();
                    return null;
                }
                TypeKind k = TypeKind.from(targetArgs.get(i));
                loads.add(new Load(slot, k));
                slot += k.slotSize();
            }
        }
        loads.add(new Load(-1, TypeKind.REFERENCE));
        int extras = after.size();
        if (extras == 0) {
            return loads;
        }
        if (mode.equals("NO_CAPTURE")) {
            reason[0] = "handler has " + extras + " extra parameter(s) after the callback info but locals is NO_CAPTURE";
            return null;
        }
        List<LocalVars.Local> locals = new ArrayList<>();
        for (LocalVars.Local l : session.locals().at(pos)) {
            if (!l.arg() && !l.receiver()) {
                locals.add(l);
            }
        }
        localsIssue[0] = true;
        for (int j = 0; j < extras; j++) {
            ClassDesc want = after.get(j);
            if (j >= locals.size()) {
                reason[0] = "handler captures " + extras + " local(s) but only " + locals.size() + " are in scope at this point";
                return null;
            }
            LocalVars.Local l = locals.get(j);
            if (!typeOk(ctx, l.type(), want)) {
                reason[0] = "captured local " + j + " has type " + l.type().displayName() + " but the handler declares " + want.displayName();
                return null;
            }
            loads.add(new Load(l.slot(), TypeKind.from(l.type())));
        }
        localsIssue[0] = false;
        return loads;
    }

    static boolean[] coerceFlags(MethodModel m) {
        boolean[] out = new boolean[m.methodTypeSymbol().parameterCount() + 1];
        List<List<Annotation>> all = new ArrayList<>();
        m.findAttribute(Attributes.runtimeInvisibleParameterAnnotations()).ifPresent(a -> all.addAll(a.parameterAnnotations()));
        m.findAttribute(Attributes.runtimeVisibleParameterAnnotations()).ifPresent(a -> all.addAll(a.parameterAnnotations()));
        for (int i = 0; i < all.size(); i++) {
            for (Annotation a : all.get(i)) {
                if (a.className().equalsString(COERCE) || a.className().equalsString(SUGAR_COERCE)) {
                    out[i % out.length] = true;
                }
            }
        }
        return out;
    }

    private static boolean intLike(ClassDesc d) {
        return d.isPrimitive() && switch (d.descriptorString()) {
            case "I", "Z", "B", "C", "S" -> true;
            default -> false;
        };
    }

    static boolean typeOk(WeaveContext ctx, ClassDesc have, ClassDesc want) {
        if (have.equals(want)) {
            return true;
        }
        if (have.isPrimitive() || want.isPrimitive()) {
            return intLike(have) && intLike(want);
        }
        return assignable(ctx, have, want);
    }


    static boolean assignable(WeaveContext ctx, ClassDesc sub, ClassDesc sup) {
        if (sub.equals(sup) || sup.equals(ConstantDescs.CD_Object)) {
            return true;
        }
        if (sub.isArray() && sup.isArray()) {
            return !sub.componentType().isPrimitive() && !sup.componentType().isPrimitive()
                    && assignable(ctx, sub.componentType(), sup.componentType());
        }
        if (sub.isArray() || sup.isArray()) {
            return false;
        }
        if (sub.equals(ctx.targetDesc)) {
            List<ClassDesc> supers = new ArrayList<>();
            ctx.target.superclass().ifPresent(s -> supers.add(s.asSymbol()));
            ctx.target.interfaces().forEach(i -> supers.add(i.asSymbol()));
            for (ClassDesc s : supers) {
                if (assignable(ctx, s, sup)) {
                    return true;
                }
            }
            return false;
        }
        if (sup.equals(ctx.targetDesc)) {
            return false;
        }
        return subtype(ctx.loader, sub.descriptorString().substring(1, sub.descriptorString().length() - 1), sup.descriptorString()
                .substring(1, sup.descriptorString().length() - 1), 0);
    }

    private static boolean subtype(ClassLoader loader, String sub, String sup, int depth) {
        if (sub.equals(sup)) {
            return true;
        }
        if (depth > 40) {
            return false;
        }
        try (java.io.InputStream in = loader.getResourceAsStream(sub + ".class")) {
            if (in == null) {
                return false;
            }
            java.lang.classfile.ClassModel m = java.lang.classfile.ClassFile.of().parse(in.readAllBytes());
            if (m.superclass().isPresent() && subtype(loader, m.superclass().get().asInternalName(), sup, depth + 1)) {
                return true;
            }
            for (var i : m.interfaces()) {
                if (subtype(loader, i.asInternalName(), sup, depth + 1)) {
                    return true;
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            return false;
        }
        return false;
    }

    static void invokeHandler(CodeBuilder cb, WeaveContext ctx, MixinSpec.TargetMethod target, Candidate cand) {
        boolean iface = ctx.target.flags().has(AccessFlag.INTERFACE);
        if (cand.isStatic()) {
            cb.invokestatic(target.owner(), cand.name(), cand.type(), iface);
        } else if (iface) {
            cb.invokeinterface(target.owner(), cand.name(), cand.type());
        } else {
            cb.invokevirtual(target.owner(), cand.name(), cand.type());
        }
    }

    static ClassDesc boxOf(ClassDesc prim) {
        return switch (prim.descriptorString()) {
            case "Z" -> ConstantDescs.CD_Boolean;
            case "B" -> ConstantDescs.CD_Byte;
            case "C" -> ConstantDescs.CD_Character;
            case "S" -> ConstantDescs.CD_Short;
            case "I" -> ConstantDescs.CD_Integer;
            case "J" -> ConstantDescs.CD_Long;
            case "F" -> ConstantDescs.CD_Float;
            default -> ConstantDescs.CD_Double;
        };
    }

    static void box(CodeBuilder cb, ClassDesc prim) {
        ClassDesc b = boxOf(prim);
        cb.invokestatic(b, "valueOf", MethodTypeDesc.of(b, prim));
    }

    static void pushDefault(CodeBuilder cb, ClassDesc type) {
        if (!type.isPrimitive()) {
            cb.aconst_null();
            return;
        }
        switch (type.descriptorString()) {
            case "J" -> cb.lconst_0();
            case "F" -> cb.fconst_0();
            case "D" -> cb.dconst_0();
            default -> cb.iconst_0();
        }
        box(cb, type);
    }

    private static void emit(CodeBuilder cb, WeaveContext ctx, MixinSpec.TargetMethod target, Planned p) {
        MixinSpec.Handler h = p.h();
        if (p.failure() != null) {
            cb.new_(ERROR);
            cb.dup();
            cb.ldc(p.failure());
            cb.invokespecial(ERROR, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String));
            cb.athrow();
            return;
        }
        ClassDesc ret = target.type().returnType();
        boolean returnsValue = !ret.equals(ConstantDescs.CD_void);
        boolean cancellable = MixinSpec.bool(MixinSpec.element(h.raw(), "cancellable"), false);
        int retSlot = -1;
        TypeKind retKind = returnsValue ? TypeKind.from(ret) : TypeKind.VOID;
        if (p.valueOnStack()) {
            retSlot = cb.allocateLocal(retKind);
            cb.storeLocal(retKind, retSlot);
        }
        ClassDesc ciType = returnsValue ? CIR : CI;
        int ci = cb.allocateLocal(TypeKind.REFERENCE);
        cb.new_(ciType);
        cb.dup();
        cb.ldc(target.name());
        cb.loadConstant(cancellable ? 1 : 0);
        if (returnsValue) {
            if (retSlot >= 0) {
                cb.loadLocal(retKind, retSlot);
                if (ret.isPrimitive()) {
                    box(cb, ret);
                }
            } else {
                pushDefault(cb, ret);
            }
            cb.invokespecial(ciType, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_boolean,
                    ConstantDescs.CD_Object));
        } else {
            cb.invokespecial(ciType, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_boolean));
        }
        cb.astore(ci);
        if (!p.cand().isStatic()) {
            cb.aload(0);
        }
        for (Load l : p.loads()) {
            if (l.slot() < 0) {
                cb.aload(ci);
            } else {
                cb.loadLocal(l.kind(), l.slot());
            }
        }
        if (p.sugar() != null) {
            Sugar.push(cb, p.sugar());
        }
        invokeHandler(cb, ctx, target, p.cand());
        if (p.sugar() != null) {
            Sugar.finish(cb, p.sugar());
        }
        if (cancellable) {
            Label go = cb.newLabel();
            cb.aload(ci);
            cb.invokevirtual(CI, "isCancelled", MethodTypeDesc.of(ConstantDescs.CD_boolean));
            cb.ifeq(go);
            if (!returnsValue) {
                cb.return_();
            } else {
                cb.aload(ci);
                if (ret.isPrimitive()) {
                    cb.invokevirtual(CIR, "getReturnValue" + ret.descriptorString(), MethodTypeDesc.of(ret));
                } else {
                    cb.invokevirtual(CIR, "getReturnValue", MethodTypeDesc.of(ConstantDescs.CD_Object));
                    cb.checkcast(ret);
                }
                cb.return_(retKind);
            }
            cb.labelBinding(go);
        }
        if (retSlot >= 0) {
            cb.loadLocal(retKind, retSlot);
        }
    }
}
