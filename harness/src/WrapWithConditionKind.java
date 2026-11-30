import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Label;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class WrapWithConditionKind implements InjectionKind {
    @Override
    public int phase() {
        return 22;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.WRAP_WITH_CONDITION) || annotationDescriptor.equals(MixinSpec.WRAP_WITH_CONDITION_V2);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, List<MixinSpec.Handler>> byIndex = new HashMap<>();
        Map<Integer, OperationSupport.Info> infos = new HashMap<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> found = CallSites.find(code, h, at);
                if (found.isEmpty()) {
                    ctx.log.println("  wrapwithcondition " + h.method().methodName().stringValue() + ": no " + at.value() + " site in " + target.name());
                }
                for (int idx : found) {
                    OperationSupport.Info info = OperationSupport.describe(els, idx);
                    if (!info.result().equals(ConstantDescs.CD_void)) {
                        throw ctx.error(h, "the " + at.value() + " site returns a value, WrapWithCondition needs a void operation");
                    }
                    List<MixinSpec.Handler> atSite = byIndex.computeIfAbsent(idx, k -> new ArrayList<>());
                    if (!atSite.contains(h)) {
                        atSite.add(h);
                        Counting.add(ctx, h);
                        plans.computeIfAbsent(idx, k -> new ArrayList<>()).add(session.plan(h, h.method(), idx));
                    }
                    infos.put(idx, info);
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
            if (hs == null) {
                cb.with(ce);
                return;
            }
            var operands = infos.get(i).operands();
            int[] slots = InsnOps.spill(cb, operands);
            Label skip = cb.newLabel();
            for (int k = hs.size() - 1; k >= 0; k--) {
                MixinSpec.Handler h = hs.get(k);
                InsnOps.reload(cb, operands, slots);
                InsnOps.invokeHandler(cb, h, target, operands, plans.get(i).get(k));
                cb.ifeq(skip);
            }
            InsnOps.reload(cb, operands, slots);
            cb.with(ce);
            cb.labelBinding(skip);
        });
    }
}
