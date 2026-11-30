import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModifyArgsKind implements InjectionKind {
    static final ClassDesc ARGS = ClassDesc.of("org.spongepowered.asm.mixin.injection.invoke.arg.Args");
    static final ClassDesc ARGS_IMPL = ClassDesc.of("org.spongepowered.asm.mixin.injection.invoke.arg.ArgsImpl");

    @Override
    public int phase() {
        return 12;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_ARGS);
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
                    ctx.log.println("  modifyargs " + h.method().methodName().stringValue() + ": no INVOKE site in " + target.name());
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
            int[] slots = InsnOps.spill(cb, params);
            int array = cb.allocateLocal(TypeKind.REFERENCE);
            cb.loadConstant(params.size());
            cb.anewarray(ConstantDescs.CD_Object);
            for (int p = 0; p < params.size(); p++) {
                cb.dup();
                cb.loadConstant(p);
                cb.loadLocal(TypeKind.from(params.get(p)), slots[p]);
                InsnOps.box(cb, params.get(p));
                cb.aastore();
            }
            cb.astore(array);
            int args = cb.allocateLocal(TypeKind.REFERENCE);
            cb.new_(ARGS_IMPL);
            cb.dup();
            cb.aload(array);
            cb.invokespecial(ARGS_IMPL, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object.arrayType()));
            cb.astore(args);
            for (int k = 0; k < hs.size(); k++) {
                MixinSpec.Handler h = hs.get(k);
                if (!h.isStatic()) {
                    if (target.isStatic()) {
                        throw ctx.error(h, "instance handler used in a static method");
                    }
                    cb.aload(0);
                }
                cb.aload(args);
                InsnOps.loadTargetArgs(cb, target, InsnOps.targetArgCount(h, target, 1));
                Sugar.push(cb, plans.get(i).get(k));
                InsnOps.callOwn(cb, target, h.isStatic(), h.newName(), h.method().methodTypeSymbol());
                Sugar.finish(cb, plans.get(i).get(k));
            }
            for (int p = 0; p < params.size(); p++) {
                cb.aload(array);
                cb.loadConstant(p);
                cb.aaload();
                InsnOps.unbox(cb, params.get(p));
            }
            cb.with(ce);
        });
    }
}
