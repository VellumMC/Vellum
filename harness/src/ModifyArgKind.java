import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModifyArgKind implements InjectionKind {
    @Override
    public int phase() {
        return 12;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_ARG);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        Map<Integer, List<MixinSpec.Handler>> sites = new HashMap<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> found = CallSites.find(code, h, at);
                if (found.isEmpty()) {
                    ctx.log.println("  modifyarg " + h.method().methodName().stringValue() + ": no INVOKE site in " + target.name());
                }
                for (int idx : found) {
                    Counting.add(ctx, h);
                    sites.computeIfAbsent(idx, k -> new ArrayList<>()).add(h);
                    plans.computeIfAbsent(idx, k -> new ArrayList<>()).add(session.plan(h, h.method(), idx));
                }
            }
        }
        if (sites.isEmpty()) {
            return null;
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            List<MixinSpec.Handler> hs = sites.get(i);
            if (hs == null || !(ce instanceof InvokeInstruction inv)) {
                cb.with(ce);
                return;
            }
            List<ClassDesc> params = inv.typeSymbol().parameterList();
            boolean hasReceiver = inv.opcode() != Opcode.INVOKESTATIC;
            List<ClassDesc> operands = new ArrayList<>();
            if (hasReceiver) {
                operands.add(inv.owner().asSymbol());
            }
            operands.addAll(params);
            int[] slots = InsnOps.spill(cb, operands);
            int receiver = hasReceiver ? 1 : 0;
            for (int k = 0; k < hs.size(); k++) {
                MixinSpec.Handler h = hs.get(k);
                int index = argumentIndex(ctx, h, inv, params);
                apply(cb, h, target, operands, slots, receiver + index, receiver, plans.get(i).get(k));
            }
            InsnOps.reload(cb, operands, slots);
            cb.with(ce);
        });
    }

    static int argumentIndex(WeaveContext ctx, MixinSpec.Handler h, InvokeInstruction inv, List<ClassDesc> params) {
        int index = MixinSpec.integer(MixinSpec.element(h.raw(), "index"), -1);
        if (index >= 0) {
            return index;
        }
        ClassDesc argType = h.method().methodTypeSymbol().returnType();
        for (int p = 0; p < params.size(); p++) {
            if (params.get(p).equals(argType)) {
                if (index >= 0) {
                    throw ctx.error(h, "several arguments of type " + argType.displayName() + ", set index");
                }
                index = p;
            }
        }
        if (index < 0) {
            throw ctx.error(h, "no argument of type " + argType.displayName() + " in " + inv.name().stringValue());
        }
        return index;
    }

    private static boolean sameShape(MixinSpec.Handler h, List<ClassDesc> operands, int receiver) {
        for (int p = receiver; p < operands.size(); p++) {
            ClassDesc want = h.method().methodTypeSymbol().parameterType(1 + p - receiver);
            if (want.isPrimitive() != operands.get(p).isPrimitive() || want.isPrimitive() && !want.equals(operands.get(p))) {
                return false;
            }
        }
        return true;
    }

    static void apply(CodeBuilder cb, MixinSpec.Handler h, MixinSpec.TargetMethod target, List<ClassDesc> operands, int[] slots, int offset,
                      int receiver, Sugar.Plan sugar) {
        int callParams = operands.size() - receiver;
        if (!h.isStatic()) {
            if (target.isStatic()) {
                throw new MixinSpec.MixinError("instance handler " + h.method().methodName().stringValue() + " cannot be used in static method " + target.name());
            }
            cb.aload(0);
        }
        TypeKind argKind = TypeKind.from(operands.get(offset));
        int leading = Sugar.leading(h.method());
        int extra = leading - 1;
        // The handler may ask for every argument of the call instead of only the one it replaces.
        boolean all = callParams > 1 && leading >= callParams
                && h.method().methodTypeSymbol().parameterList().subList(0, callParams).equals(operands.subList(receiver, operands.size()));
        if (!all) {
            cb.loadLocal(argKind, slots[offset]);
        }
        if (all) {
            for (int p = receiver; p < operands.size(); p++) {
                cb.loadLocal(TypeKind.from(operands.get(p)), slots[p]);
            }
            InsnOps.loadTargetArgs(cb, target, InsnOps.targetArgCount(h, target, callParams));
        } else if (extra == callParams && callParams > 0 && sameShape(h, operands, receiver)) {
            for (int p = receiver; p < operands.size(); p++) {
                cb.loadLocal(TypeKind.from(operands.get(p)), slots[p]);
            }
        } else {
            InsnOps.loadTargetArgs(cb, target, InsnOps.targetArgCount(h, target, 1));
        }
        Sugar.push(cb, sugar);
        InsnOps.callOwn(cb, target, h.isStatic(), h.newName(), h.method().methodTypeSymbol());
        Sugar.finish(cb, sugar);
        InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), operands.get(offset));
        cb.storeLocal(argKind, slots[offset]);
    }
}
