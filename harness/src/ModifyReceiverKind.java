import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModifyReceiverKind implements InjectionKind {
    @Override
    public int phase() {
        return 20;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_RECEIVER);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    static boolean hasReceiver(CodeElement e) {
        if (e instanceof InvokeInstruction i) {
            return i.opcode() != Opcode.INVOKESTATIC && !i.name().equalsString("<init>");
        }
        return e instanceof FieldInstruction f && (f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.PUTFIELD);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, List<MixinSpec.Handler>> sites = new HashMap<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> found = CallSites.find(code, h, at);
                if (found.isEmpty()) {
                    ctx.log.println("  modifyreceiver " + h.method().methodName().stringValue() + ": no " + at.value() + " site in " + target.name());
                }
                for (int idx : found) {
                    if (!hasReceiver(els.get(idx))) {
                        throw ctx.error(h, "the " + at.value() + " site has no receiver to modify: " + els.get(idx));
                    }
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
            if (hs == null) {
                cb.with(ce);
                return;
            }
            List<ClassDesc> operands = OperationSupport.describe(els, i).operands();
            int[] slots = InsnOps.spill(cb, operands);
            for (int k = 0; k < hs.size(); k++) {
                MixinSpec.Handler h = hs.get(k);
                InsnOps.reload(cb, operands, slots);
                InsnOps.invokeHandler(cb, h, target, operands, plans.get(i).get(k));
                InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), operands.getFirst());
                cb.storeLocal(TypeKind.REFERENCE, slots[0]);
            }
            InsnOps.reload(cb, operands, slots);
            cb.with(ce);
        });
    }
}
