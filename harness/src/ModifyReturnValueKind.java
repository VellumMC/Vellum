import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModifyReturnValueKind implements InjectionKind {
    @Override
    public int phase() {
        return 25;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_RETURN_VALUE);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        ClassDesc ret = target.type().returnType();
        if (ret.equals(ConstantDescs.CD_void)) {
            throw ctx.error(handlers.get(0), "cannot modify the return value of a void method");
        }
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        List<CodeElement> els = code.elementList();
        for (int i = 0; i < els.size(); i++) {
            if (els.get(i) instanceof ReturnInstruction) {
                List<Sugar.Plan> at = new ArrayList<>();
                for (MixinSpec.Handler h : handlers) {
                    Counting.add(ctx, h);
                    at.add(session.plan(h, h.method(), i));
                }
                plans.put(i, at);
            }
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            if (ce instanceof ReturnInstruction) {
                for (int k = 0; k < handlers.size(); k++) {
                    MixinSpec.Handler h = handlers.get(k);
                    InsnOps.invokeHandler(cb, h, target, List.of(ret), plans.get(i).get(k));
                    InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), ret);
                }
            }
            cb.with(ce);
        });
    }
}
