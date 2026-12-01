import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModifyVariableKind implements InjectionKind {
    /** Before redirects, so a point after a call is still found when another mixin replaces the call. */
    @Override
    public int phase() {
        return 10;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_VARIABLE);
    }

    record Plan(MixinSpec.Handler h, LocalVars.Local local, Sugar.Plan sugar) {
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        InjectKind.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            var ht = h.method().methodTypeSymbol();
            if (ht.parameterCount() < 1 || !ht.parameterType(0).equals(ht.returnType())) {
                throw ctx.error(h, "a ModifyVariable handler takes the variable value and returns the new value of the same type");
            }
            if (!h.isStatic() && target.isStatic()) {
                throw ctx.error(h, "instance handler cannot be used in static method " + target.name());
            }
            for (MixinSpec.At at : h.ats()) {
                boolean slotPoint = at.value().equals("LOAD") || at.value().equals("STORE");
                MixinSpec.At search = slotPoint && at.ordinal() >= 0
                        ? new MixinSpec.At(at.id(), at.value(), at.target(), -1, at.shift(), at.by(), at.opcode(), at.args()) : at;
                int seen = 0;
                var points = InjectionPoints.find(ctx, h, target, code, search);
                if (points.isEmpty()) {
                    InjectKind.tally(ctx).hints.put(h, "no " + at.value() + " point found in " + target.name());
                }
                for (int pos : points) {
                    LocalVars.Local local = select(ctx, h, at, session.locals(), els, pos, ht.returnType());
                    if (local == null) {
                        InjectKind.tally(ctx).hints.put(h, "no local of type " + ht.returnType().displayName() + " matched at " + at.value()
                                + " in " + target.name() + ", locals there: " + session.locals().at(pos));
                        continue;
                    }
                    if (slotPoint && slotAt(els, pos, at.value().equals("LOAD")) != local.slot()) {
                        continue;
                    }
                    if (slotPoint && at.ordinal() >= 0 && seen++ != at.ordinal()) {
                        continue;
                    }
                    InjectKind.tally(ctx).add(h);
                    plans.computeIfAbsent(pos, k -> new ArrayList<>()).add(new Plan(h, local, session.plan(h, h.method(), pos)));
                }
            }
        }
        if (plans.isEmpty()) {
            return null;
        }
        int[] counter = {0};
        return session.wrap((cb, ce) -> {
            int i = counter[0]++;
            List<Plan> ps = plans.get(i);
            if (ps != null) {
                for (Plan p : ps) {
                    TypeKind kind = TypeKind.from(p.local().type());
                    if (!p.h().isStatic()) {
                        cb.aload(0);
                    }
                    cb.loadLocal(kind, p.local().slot());
                    int slot = target.isStatic() ? 0 : 1;
                    List<ClassDesc> targetArgs = target.type().parameterList();
                    for (int a = 0; a < Sugar.leading(p.h().method()) - 1 && a < targetArgs.size(); a++) {
                        TypeKind ak = TypeKind.from(targetArgs.get(a));
                        cb.loadLocal(ak, slot);
                        slot += ak.slotSize();
                    }
                    Sugar.push(cb, p.sugar());
                    if (p.h().isStatic()) {
                        InsnOps.callOwn(cb, target, true, p.h().newName(), p.h().method().methodTypeSymbol());
                    } else {
                        InsnOps.callOwn(cb, target, false, p.h().newName(), p.h().method().methodTypeSymbol());
                    }
                    Sugar.finish(cb, p.sugar());
                    cb.storeLocal(kind, p.local().slot());
                }
            }
            cb.with(ce);
        });
    }

    static int slotAt(List<CodeElement> els, int pos, boolean load) {
        if (load) {
            for (int j = pos; j < els.size(); j++) {
                if (els.get(j) instanceof Instruction) {
                    return els.get(j) instanceof LoadInstruction l ? l.slot() : -1;
                }
            }
        } else {
            for (int j = pos - 1; j >= 0; j--) {
                if (els.get(j) instanceof Instruction) {
                    return els.get(j) instanceof StoreInstruction s ? s.slot() : -1;
                }
            }
        }
        return -1;
    }

    static LocalVars.Local select(WeaveContext ctx, MixinSpec.Handler h, MixinSpec.At at, LocalVars lv, List<CodeElement> els, int pos, ClassDesc type) {
        int index = MixinSpec.integer(MixinSpec.element(h.raw(), "index"), -1);
        int ordinal = MixinSpec.integer(MixinSpec.element(h.raw(), "ordinal"), -1);
        boolean argsOnly = MixinSpec.bool(MixinSpec.element(h.raw(), "argsOnly"), false);
        List<String> names = MixinSpec.strings(MixinSpec.element(h.raw(), "name"));
        List<LocalVars.Local> candidates = new ArrayList<>();
        for (LocalVars.Local l : lv.at(pos)) {
            if (l.receiver() || !l.type().equals(type) || (argsOnly && !l.arg())) {
                continue;
            }
            candidates.add(l);
        }
        if (index >= 0) {
            for (LocalVars.Local l : candidates) {
                if (l.slot() == index) {
                    return l;
                }
            }
            return null;
        }
        if (!names.isEmpty()) {
            for (LocalVars.Local l : candidates) {
                if (l.name() != null && names.contains(l.name())) {
                    return l;
                }
            }
            return null;
        }
        if (ordinal >= 0) {
            if (ordinal < candidates.size()) {
                return candidates.get(ordinal);
            }
            return null;
        }
        if (at.value().equals("STORE")) {
            for (int j = pos - 1; j >= 0; j--) {
                if (els.get(j) instanceof Instruction) {
                    if (els.get(j) instanceof StoreInstruction s) {
                        return forSlot(ctx, h, candidates, s.slot());
                    }
                    break;
                }
            }
        }
        if (at.value().equals("LOAD")) {
            for (int j = pos; j < els.size(); j++) {
                if (els.get(j) instanceof Instruction) {
                    if (els.get(j) instanceof LoadInstruction l) {
                        return forSlot(ctx, h, candidates, l.slot());
                    }
                    break;
                }
            }
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        throw ctx.error(h, candidates.isEmpty() ? "no variable of type " + type.displayName() + " in scope"
                : candidates.size() + " variables of type " + type.displayName() + " in scope, set ordinal, index or name");
    }

    static LocalVars.Local forSlot(WeaveContext ctx, MixinSpec.Handler h, List<LocalVars.Local> candidates, int slot) {
        for (LocalVars.Local l : candidates) {
            if (l.slot() == slot) {
                return l;
            }
        }
        throw ctx.error(h, "the variable in slot " + slot + " does not have the handler's type");
    }
}
