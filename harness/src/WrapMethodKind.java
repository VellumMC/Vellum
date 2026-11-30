import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeAnnotation;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.classfile.instruction.LocalVariableType;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class WrapMethodKind implements InjectionKind {
    static final String WRAPPED = "wrapmethod.wrapped";

    @Override
    public int phase() {
        return 50;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.WRAP_METHOD);
    }

    record BodyShare(int slot, ClassDesc iface) {
    }

    record Wrapped(String copyName, List<String> impls, List<MixinSpec.Handler> handlers, MethodModel original, List<ClassDesc> extras,
                   int[] from, int[] to, List<BodyShare> shares, int prologueEnd) {
    }

    @Override
    @SuppressWarnings("unchecked")
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        if (target.name().equals("<init>") || target.name().equals("<clinit>")) {
            throw ctx.error(handlers.get(0), "WrapMethod cannot wrap a constructor or static initializer");
        }
        int operandCount = target.type().parameterCount() + 1;
        for (MixinSpec.Handler each : handlers) {
            if (!each.isStatic() && target.isStatic()) {
                throw ctx.error(each, "instance handler cannot wrap the static method " + target.name());
            }
            Counting.add(ctx, each);
            if (Sugar.leading(each.method()) != operandCount) {
                throw ctx.error(each, "a WrapMethod handler takes the arguments of " + target.name() + ", the Operation and then only"
                        + " @Local, @Share parameters");
            }
        }
        MixinSpec.Handler h = handlers.get(handlers.size() - 1);
        List<CodeElement> els = code.elementList();
        Sugar.Session session = Sugar.session(ctx, target, code);
        List<Sugar.Plan> plans = new ArrayList<>();
        List<ClassDesc> extras = new ArrayList<>();
        int[] from = new int[handlers.size()];
        int[] to = new int[handlers.size()];
        for (int k = 0; k < handlers.size(); k++) {
            plans.add(session.plan(handlers.get(k), handlers.get(k).method(), 0));
            from[k] = extras.size();
            if (k < handlers.size() - 1) {
                extras.addAll(OperationSupport.sugarTypes(handlers.get(k)));
            }
            to[k] = extras.size();
        }
        List<BodyShare> shares = new ArrayList<>();
        for (CodeElement e : els) {
            if (e instanceof LocalVariable v && v.name().stringValue().startsWith(Sugar.SHARE_PREFIX)) {
                shares.add(new BodyShare(v.slot(), v.typeSymbol()));
            }
        }
        for (BodyShare s : shares) {
            extras.add(s.iface());
        }
        List<Wrapped> wrapped = (List<Wrapped>) ctx.scratch.computeIfAbsent(WRAPPED, k -> new ArrayList<Wrapped>());
        String base = target.name().replaceAll("[^A-Za-z0-9]", "_") + "$" + wrapped.size();
        List<String> impls = new ArrayList<>();
        for (int i = 0; i < handlers.size(); i++) {
            impls.add("vellum$wrapop$" + base + "$" + i);
        }
        wrapped.add(new Wrapped("vellum$wrapped$" + base, impls, handlers, target.model(), extras, from, to, shares, Sugar.prologueEnd(els)));
        boolean[] done = {false};
        int last = handlers.size() - 1;
        return InsnOps.wrap(session, (cb, ce) -> {
            if (done[0] || !(ce instanceof Instruction)) {
                return;
            }
            done[0] = true;
            for (BodyShare s : shares) {
                ClassDesc impl = ClassDesc.of(s.iface().packageName() + "." + s.iface().displayName() + "Impl");
                cb.new_(impl);
                cb.dup();
                cb.invokespecial(impl, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void));
                cb.astore(s.slot());
            }
            if (!h.isStatic()) {
                cb.aload(0);
            }
            InsnOps.loadTargetArgs(cb, target);
            OperationSupport.pushOperation(cb, target.owner(), impls.get(last), !target.isStatic(), extras, () -> {
                for (int k = 0; k < last; k++) {
                    Sugar.push(cb, plans.get(k));
                }
                for (BodyShare s : shares) {
                    cb.aload(s.slot());
                }
            });
            Sugar.push(cb, plans.get(last));
            InsnOps.callOwn(cb, target, h.isStatic(), h.newName(), h.method().methodTypeSymbol());
            Sugar.finish(cb, plans.get(last));
            for (int k = 0; k < last; k++) {
                Sugar.finish(cb, plans.get(k));
            }
            ClassDesc ret = target.type().returnType();
            if (ret.equals(ConstantDescs.CD_void)) {
                cb.return_();
            } else {
                InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), ret);
                cb.return_(TypeKind.from(ret));
            }
        });
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        List<Wrapped> wrapped = (List<Wrapped>) ctx.scratch.get(WRAPPED);
        if (wrapped != null) {
            for (Wrapped w : wrapped) {
                define(ctx, cb, w);
            }
        }
        Counting.verify(ctx, handlers);
    }

    private static void define(WeaveContext ctx, ClassBuilder cb, Wrapped w) {
        MethodModel m = w.original();
        boolean iface = ctx.target.flags().has(AccessFlag.INTERFACE);
        boolean isStatic = m.flags().has(AccessFlag.STATIC);
        MethodTypeDesc type = m.methodTypeSymbol();
        int copyFlags = AccessFlag.PRIVATE.mask() | AccessFlag.SYNTHETIC.mask() | (isStatic ? AccessFlag.STATIC.mask() : 0);
        int shareFrom = w.extras().size() - w.shares().size();
        List<ClassDesc> hiddenTypes = new ArrayList<>();
        for (BodyShare s : w.shares()) {
            hiddenTypes.add(s.iface());
        }
        MethodTypeDesc copyType = hiddenTypes.isEmpty() ? type : type.insertParameterTypes(type.parameterCount(), hiddenTypes.toArray(new ClassDesc[0]));
        int paramEnd = paramSlots(type, isStatic);
        cb.withMethod(w.copyName(), copyType, copyFlags, mb -> mb.transformCode(m.code().get(),
                InsnOps.keepAnnotations(w.shares().isEmpty() ? (cb2, ce) -> cb2.with(ce) : adopt(w, paramEnd))));
        MethodTypeDesc implType = OperationSupport.implType(w.extras());
        List<ClassDesc> params = type.parameterList();
        for (int n = 0; n < w.impls().size(); n++) {
            int level = n;
            cb.withMethod(w.impls().get(n), implType, copyFlags, mb -> mb.withCode(code -> {
                MixinSpec.Handler h = level == 0 ? null : w.handlers().get(level - 1);
                int slot = isStatic ? 0 : 1;
                int[] extraSlots = new int[w.extras().size()];
                for (int i = 0; i < extraSlots.length; i++) {
                    extraSlots[i] = slot;
                    slot += TypeKind.from(w.extras().get(i)).slotSize();
                }
                if (h != null && !h.isStatic()) {
                    if (isStatic) {
                        throw ctx.error(h, "instance handler cannot wrap a static method");
                    }
                    code.aload(0);
                } else if (h == null && !isStatic) {
                    code.aload(0);
                }
                for (int i = 0; i < params.size(); i++) {
                    code.aload(slot);
                    code.loadConstant(i);
                    code.aaload();
                    InsnOps.unbox(code, params.get(i));
                }
                if (h == null) {
                    for (int i = shareFrom; i < extraSlots.length; i++) {
                        code.aload(extraSlots[i]);
                    }
                    if (isStatic) {
                        code.invokestatic(ctx.targetDesc, w.copyName(), copyType, iface);
                    } else if (iface) {
                        code.invokeinterface(ctx.targetDesc, w.copyName(), copyType);
                    } else {
                        code.invokevirtual(ctx.targetDesc, w.copyName(), copyType);
                    }
                } else {
                    OperationSupport.pushOperation(code, ctx.targetDesc, w.impls().get(level - 1), !isStatic, w.extras(),
                            () -> InsnOps.reload(code, w.extras(), extraSlots));
                    int k = level - 1;
                    for (int i = w.from()[k]; i < w.to()[k]; i++) {
                        code.loadLocal(TypeKind.from(w.extras().get(i)), extraSlots[i]);
                    }
                    InsnOps.callOwn(code, new MixinSpec.TargetMethod(ctx.targetDesc, m, isStatic, type, m.methodName().stringValue(), iface),
                            h.isStatic(), h.newName(), h.method().methodTypeSymbol());
                }
                OperationSupport.finish(code, type.returnType());
            }));
        }
    }

    private static int paramSlots(MethodTypeDesc type, boolean isStatic) {
        int end = isStatic ? 0 : 1;
        for (ClassDesc p : type.parameterList()) {
            end += TypeKind.from(p).slotSize();
        }
        return end;
    }

    private static CodeTransform adopt(Wrapped w, int paramEnd) {
        int hidden = w.shares().size();
        int[] index = {0};
        return (cb, ce) -> {
            if (index[0]++ == w.prologueEnd()) {
                for (int j = 0; j < hidden; j++) {
                    cb.aload(paramEnd + j);
                    cb.astore(shift(w.shares().get(j).slot(), paramEnd, hidden));
                }
            }
            switch (ce) {
                case LoadInstruction l -> cb.loadLocal(l.typeKind(), shift(l.slot(), paramEnd, hidden));
                case StoreInstruction s -> cb.storeLocal(s.typeKind(), shift(s.slot(), paramEnd, hidden));
                case IncrementInstruction n -> cb.iinc(shift(n.slot(), paramEnd, hidden), n.constant());
                case LocalVariable v -> cb.localVariable(shift(v.slot(), paramEnd, hidden), v.name(), v.type(), v.startScope(), v.endScope());
                case LocalVariableType v ->
                        cb.localVariableType(shift(v.slot(), paramEnd, hidden), v.name(), v.signature(), v.startScope(), v.endScope());
                case RuntimeVisibleTypeAnnotationsAttribute a -> cb.with(RuntimeVisibleTypeAnnotationsAttribute.of(shifted(a.annotations(), paramEnd, hidden)));
                case RuntimeInvisibleTypeAnnotationsAttribute a ->
                        cb.with(RuntimeInvisibleTypeAnnotationsAttribute.of(shifted(a.annotations(), paramEnd, hidden)));
                default -> cb.with(ce);
            }
        };
    }

    private static int shift(int slot, int paramEnd, int hidden) {
        return slot < paramEnd ? slot : slot + hidden;
    }

    private static List<TypeAnnotation> shifted(List<TypeAnnotation> all, int paramEnd, int hidden) {
        List<TypeAnnotation> out = new ArrayList<>();
        for (TypeAnnotation a : all) {
            if (a.targetInfo() instanceof TypeAnnotation.LocalVarTarget t) {
                List<TypeAnnotation.LocalVarTargetInfo> table = new ArrayList<>();
                for (TypeAnnotation.LocalVarTargetInfo i : t.table()) {
                    table.add(TypeAnnotation.LocalVarTargetInfo.of(i.startLabel(), i.endLabel(), shift(i.index(), paramEnd, hidden)));
                }
                out.add(TypeAnnotation.of(TypeAnnotation.TargetInfo.ofVariable(t.targetType(), table), a.targetPath(), a.annotation()));
            } else {
                out.add(a);
            }
        }
        return out;
    }
}
