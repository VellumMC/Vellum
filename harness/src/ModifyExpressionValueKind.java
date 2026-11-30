import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ModifyExpressionValueKind implements InjectionKind {
    @Override
    public int phase() {
        return 21;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_EXPRESSION_VALUE);
    }

    private static boolean explicitOpcode(MixinSpec.At at) {
        return at.opcode() >= 0 || at.args().stream().anyMatch(a -> a.startsWith("opcode="));
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, List<MixinSpec.Handler>> byIndex = new HashMap<>();
        Map<Integer, ClassDesc> types = new HashMap<>();
        Set<Integer> before = new HashSet<>();
        Map<Integer, Boolean> negates = new HashMap<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> found = CallSites.find(code, h, at);
                if (found.isEmpty()) {
                    ctx.log.println("  modifyexpressionvalue " + h.method().methodName().stringValue() + ": no " + at.value() + " site in " + target.name());
                }
                for (int idx : found) {
                    OperationSupport.Info info = OperationSupport.describeValue(els, idx);
                    boolean put = els.get(idx) instanceof FieldInstruction pf && (pf.opcode() == Opcode.PUTFIELD || pf.opcode() == Opcode.PUTSTATIC);
                    if (put && !explicitOpcode(at) && !at.value().equals(ExpressionMatcher.VALUE)) {
                        ctx.log.println("  modifyexpressionvalue " + h.method().methodName().stringValue() + ": skipped the write of "
                                + ((FieldInstruction) els.get(idx)).name().stringValue() + ", set opcode in the @At to choose");
                        continue;
                    }
                    if (put) {
                        before.add(info.index());
                    }
                    if (els.get(idx) instanceof BranchInstruction && !negates.containsKey(info.index())) {
                        negates.put(info.index(), ExpressionMatcher.negatesJump(code, h, at, idx));
                    }
                    if (info.result().equals(ConstantDescs.CD_void)) {
                        if (els.get(idx) instanceof FieldInstruction f && !explicitOpcode(at)) {
                            ctx.log.println("  modifyexpressionvalue " + h.method().methodName().stringValue() + ": skipped the write of "
                                    + f.name().stringValue() + ", set opcode in the @At to choose");
                            continue;
                        }
                        throw ctx.error(h, "the " + at.value() + " site " + els.get(idx) + " does not produce a value to modify;"
                                + " use WrapOperation to intercept a field write");
                    }
                    List<MixinSpec.Handler> atSite = byIndex.computeIfAbsent(info.index(), k -> new ArrayList<>());
                    if (!atSite.contains(h)) {
                        atSite.add(h);
                        Counting.add(ctx, h);
                        plans.computeIfAbsent(info.index(), k -> new ArrayList<>()).add(session.plan(h, h.method(), info.index()));
                    }
                    types.put(info.index(), info.result());
                }
            }
        }
        if (byIndex.isEmpty()) {
            return null;
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            List<MixinSpec.Handler> hs = byIndex.get(i);
            boolean branch = hs != null && ce instanceof BranchInstruction;
            if (branch) {
                OperationSupport.branchValue(cb, (BranchInstruction) ce, negates.get(i));
            } else if (!before.contains(i)) {
                cb.with(ce);
            }
            if (hs != null) {
                for (int k = 0; k < hs.size(); k++) {
                    MixinSpec.Handler h = hs.get(k);
                    InsnOps.invokeHandler(cb, h, target, List.of(types.get(i)), plans.get(i).get(k));
                    InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), types.get(i));
                }
                if (branch) {
                    OperationSupport.branchJump(cb, (BranchInstruction) ce, negates.get(i));
                } else if (before.contains(i)) {
                    cb.with(ce);
                }
            }
        });
    }
}
