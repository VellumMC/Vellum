import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.attribute.RuntimeInvisibleTypeAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleTypeAnnotationsAttribute;
import java.lang.classfile.TypeAnnotation;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class InsnOps {
    private InsnOps() {
    }

    static ClassDesc wrapper(ClassDesc primitive) {
        return switch (primitive.descriptorString()) {
            case "I" -> ConstantDescs.CD_Integer;
            case "J" -> ConstantDescs.CD_Long;
            case "F" -> ConstantDescs.CD_Float;
            case "D" -> ConstantDescs.CD_Double;
            case "Z" -> ConstantDescs.CD_Boolean;
            case "B" -> ConstantDescs.CD_Byte;
            case "S" -> ConstantDescs.CD_Short;
            case "C" -> ConstantDescs.CD_Character;
            default -> throw new IllegalArgumentException(primitive.descriptorString());
        };
    }

    static String unboxName(ClassDesc primitive) {
        return switch (primitive.descriptorString()) {
            case "I" -> "intValue";
            case "J" -> "longValue";
            case "F" -> "floatValue";
            case "D" -> "doubleValue";
            case "Z" -> "booleanValue";
            case "B" -> "byteValue";
            case "S" -> "shortValue";
            case "C" -> "charValue";
            default -> throw new IllegalArgumentException(primitive.descriptorString());
        };
    }

    static void box(CodeBuilder cb, ClassDesc type) {
        if (type.isPrimitive() && !type.equals(ConstantDescs.CD_void)) {
            ClassDesc w = wrapper(type);
            cb.invokestatic(w, "valueOf", MethodTypeDesc.of(w, type));
        }
    }

    static void unbox(CodeBuilder cb, ClassDesc type) {
        if (type.isPrimitive()) {
            ClassDesc w = wrapper(type);
            cb.checkcast(w);
            cb.invokevirtual(w, unboxName(type), MethodTypeDesc.of(type));
        } else if (!type.equals(ConstantDescs.CD_Object)) {
            cb.checkcast(type);
        }
    }

    static int[] spill(CodeBuilder cb, List<ClassDesc> types) {
        int[] slots = new int[types.size()];
        for (int i = types.size() - 1; i >= 0; i--) {
            TypeKind tk = TypeKind.from(types.get(i));
            slots[i] = cb.allocateLocal(tk);
            cb.storeLocal(tk, slots[i]);
        }
        return slots;
    }

    static void reload(CodeBuilder cb, List<ClassDesc> types, int[] slots) {
        for (int i = 0; i < types.size(); i++) {
            cb.loadLocal(TypeKind.from(types.get(i)), slots[i]);
        }
    }

    static void loadTargetArgs(CodeBuilder cb, MixinSpec.TargetMethod target) {
        loadTargetArgs(cb, target, target.type().parameterCount());
    }

    static List<ClassDesc> concat(List<ClassDesc> a, List<ClassDesc> b) {
        List<ClassDesc> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    static void invokeHandler(CodeBuilder cb, MixinSpec.Handler h, MixinSpec.TargetMethod target, List<ClassDesc> operands,
                              Sugar.Plan sugar) {
        if (sugar == null) {
            invokeHandler(cb, h, target, operands, b -> {
            }, b -> {
            });
        } else {
            invokeHandler(cb, h, target, operands, b -> Sugar.push(b, sugar), b -> Sugar.finish(b, sugar));
        }
    }

    static void invokeHandler(CodeBuilder cb, MixinSpec.Handler h, MixinSpec.TargetMethod target, List<ClassDesc> operands,
                              Consumer<CodeBuilder> push, Consumer<CodeBuilder> finish) {
        MethodTypeDesc ht = h.method().methodTypeSymbol();
        int targetArgs = targetArgCount(h, target, operands.size());
        if (h.isStatic()) {
            loadTargetArgs(cb, target, targetArgs);
            push.accept(cb);
            InsnOps.callOwn(cb, target, true, h.newName(), ht);
            finish.accept(cb);
            return;
        }
        if (target.isStatic()) {
            throw new MixinSpec.MixinError("instance handler " + h.method().methodName().stringValue() + " cannot be used in static method " + target.name());
        }
        int[] slots = spill(cb, operands);
        cb.aload(0);
        reload(cb, operands, slots);
        loadTargetArgs(cb, target, targetArgs);
        push.accept(cb);
        InsnOps.callOwn(cb, target, false, h.newName(), ht);
        finish.accept(cb);
    }

    static void invokeHandlerDroppingFirst(CodeBuilder cb, MixinSpec.Handler h, MixinSpec.TargetMethod target, List<ClassDesc> operands,
                                           Sugar.Plan sugar) {
        MethodTypeDesc ht = h.method().methodTypeSymbol();
        List<ClassDesc> kept = operands.subList(1, operands.size());
        int targetArgs = targetArgCount(h, target, kept.size());
        if (!h.isStatic() && target.isStatic()) {
            throw new MixinSpec.MixinError("instance handler " + h.method().methodName().stringValue() + " cannot be used in static method " + target.name());
        }
        int[] slots = spill(cb, operands);
        if (!h.isStatic()) {
            cb.aload(0);
        }
        reload(cb, kept, java.util.Arrays.copyOfRange(slots, 1, slots.length));
        loadTargetArgs(cb, target, targetArgs);
        if (sugar != null) {
            Sugar.push(cb, sugar);
        }
        callOwn(cb, target, h.isStatic(), h.newName(), ht);
        if (sugar != null) {
            Sugar.finish(cb, sugar);
        }
    }

    static void castResult(CodeBuilder cb, ClassDesc produced, ClassDesc wanted) {
        if (!wanted.isPrimitive() && !wanted.equals(ConstantDescs.CD_Object) && !produced.equals(wanted)) {
            cb.checkcast(wanted);
        }
    }

    static void callOwn(CodeBuilder cb, MixinSpec.TargetMethod target, boolean isStatic, String name, MethodTypeDesc type) {
        if (isStatic) {
            cb.invokestatic(target.owner(), name, type, target.ownerInterface());
        } else if (target.ownerInterface()) {
            cb.invokeinterface(target.owner(), name, type);
        } else {
            cb.invokevirtual(target.owner(), name, type);
        }
    }

    static void loadTargetArgs(CodeBuilder cb, MixinSpec.TargetMethod target, int count) {
        int slot = target.isStatic() ? 0 : 1;
        List<ClassDesc> params = target.type().parameterList();
        for (int i = 0; i < count; i++) {
            TypeKind tk = TypeKind.from(params.get(i));
            cb.loadLocal(tk, slot);
            slot += tk.slotSize();
        }
    }

    static int targetArgCount(MixinSpec.Handler h, MixinSpec.TargetMethod target, int operandCount) {
        int extra = Sugar.leading(h.method()) - operandCount;
        if (extra <= 0) {
            return 0;
        }
        List<ClassDesc> have = target.type().parameterList();
        MethodTypeDesc ht = h.method().methodTypeSymbol();
        if (extra > have.size()) {
            throw new MixinSpec.MixinError("handler " + h.method().methodName().stringValue() + " has " + extra
                    + " parameter(s) after the site operands without @Local or @Share, but " + target.name() + " has only "
                    + have.size() + " parameter(s)");
        }
        for (int i = 0; i < extra; i++) {
            ClassDesc want = ht.parameterType(operandCount + i);
            if (want.isPrimitive() != have.get(i).isPrimitive() || want.isPrimitive() && !want.equals(have.get(i))) {
                throw new MixinSpec.MixinError("handler " + h.method().methodName().stringValue() + " parameter " + (operandCount + i)
                        + " is " + want.displayName() + " but parameter " + i + " of " + target.name() + " is " + have.get(i).displayName());
            }
        }
        return extra;
    }

    static CodeTransform wrap(Sugar.Session session, CodeTransform inner) {
        return keepAnnotations(session.wrap(inner));
    }

    private static boolean hasLocalTarget(List<TypeAnnotation> annotations) {
        for (TypeAnnotation a : annotations) {
            if (a.targetInfo() instanceof TypeAnnotation.LocalVarTarget) {
                return true;
            }
        }
        return false;
    }

    static CodeElement refreshed(CodeElement ce) {
        if (ce instanceof RuntimeVisibleTypeAnnotationsAttribute a && hasLocalTarget(a.annotations())) {
            return RuntimeVisibleTypeAnnotationsAttribute.of(a.annotations());
        }
        if (ce instanceof RuntimeInvisibleTypeAnnotationsAttribute a && hasLocalTarget(a.annotations())) {
            return RuntimeInvisibleTypeAnnotationsAttribute.of(a.annotations());
        }
        return ce;
    }

    static CodeTransform keepAnnotations(CodeTransform inner) {
        return new CodeTransform() {
            @Override
            public void accept(CodeBuilder cb, CodeElement ce) {
                inner.accept(cb, refreshed(ce));
            }

            @Override
            public void atStart(CodeBuilder cb) {
                inner.atStart(cb);
            }

            @Override
            public void atEnd(CodeBuilder cb) {
                inner.atEnd(cb);
            }
        };
    }
}
