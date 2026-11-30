import java.lang.classfile.Annotation;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MergeAccessor {
    private MergeAccessor() {
    }

    record Result(int flags, MethodTypeDesc type, Consumer<CodeBuilder> body, String mutableField) {
    }

    private static final Pattern PROPERTY = Pattern.compile("^(get|set|is)([A-Z0-9_$].*)$");
    private static final Pattern INVOKE = Pattern.compile("^(invoke|call)([A-Z0-9_$].*)$");
    private static final Pattern FACTORY = Pattern.compile("^(new|create)([A-Z0-9_$].*)?$");

    static Result generate(MergePlan plan, MergePlan.Unit u, MethodModel m, Annotation ann, boolean invoker) {
        String explicit = MixinSpec.string(MixinSpec.element(ann, "value"), "");
        MethodTypeDesc type = u.map.type(m.methodTypeSymbol());
        int base = m.flags().flagsMask() & ~(AccessFlag.ABSTRACT.mask() | AccessFlag.NATIVE.mask());
        if (u.isInterface) {
            base |= AccessFlag.PUBLIC.mask();
        }
        String name = m.methodName().stringValue();
        return invoker ? invoker(plan, u, m, explicit, type, base, name) : accessor(plan, u, m, explicit, type, base, name);
    }

    private static String decapitalize(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static boolean isStatic(int flags) {
        return (flags & AccessFlag.STATIC.mask()) != 0;
    }

    private static boolean compatible(ClassDesc from, ClassDesc to) {
        if (from.isPrimitive() || to.isPrimitive()) {
            return from.equals(to);
        }
        return true;
    }

    private static void convert(CodeBuilder cb, ClassDesc from, ClassDesc to) {
        if (!from.isPrimitive() && !to.isPrimitive() && !from.equals(to) && !to.equals(ConstantDescs.CD_Object)) {
            cb.checkcast(to);
        }
    }

    private static Result accessor(MergePlan plan, MergePlan.Unit u, MethodModel m, String explicit, MethodTypeDesc type, int flags,
                                   String name) {
        boolean getter = type.parameterCount() == 0 && !type.returnType().equals(ConstantDescs.CD_void);
        boolean setter = type.parameterCount() == 1 && type.returnType().equals(ConstantDescs.CD_void);
        if (!getter && !setter) {
            throw plan.error(u, name, "@Accessor must be a getter with no arguments or a void setter with one argument");
        }
        List<String> candidates = new ArrayList<>();
        if (!explicit.isEmpty()) {
            candidates.add(explicit);
        } else {
            Matcher match = PROPERTY.matcher(name);
            if (match.matches()) {
                candidates.add(decapitalize(match.group(2)));
                candidates.add(match.group(2));
            }
            candidates.add(name);
        }
        ClassDesc valueType = getter ? type.returnType() : type.parameterType(0);
        FieldModel field = null;
        for (String c : candidates) {
            for (FieldModel f : plan.target.fields()) {
                if (f.fieldName().equalsString(c) && compatible(f.fieldTypeSymbol(), valueType)) {
                    field = f;
                    break;
                }
            }
            if (field != null) {
                break;
            }
        }
        if (field == null) {
            throw plan.error(u, name, "@Accessor target field " + candidates + " not found in the target");
        }
        boolean fieldStatic = field.flags().has(AccessFlag.STATIC);
        if (isStatic(flags) && !fieldStatic) {
            throw plan.error(u, name, "static @Accessor cannot reach instance field " + field.fieldName().stringValue());
        }
        String mutable = null;
        if (setter && field.flags().has(AccessFlag.FINAL)) {
            if (MixinSpec.find(m, MixinSpec.MUTABLE) != null) {
                mutable = MergeMap.fieldKey(field.fieldName().stringValue(), field.fieldTypeSymbol());
            } else if (plan.ctx.log != null) {
                plan.ctx.log.println("  mixin: " + name + " for final field " + MixinSpec.className(plan.targetDesc) + "::"
                        + field.fieldName().stringValue() + " is not @Mutable");
            }
        }
        String fieldName = field.fieldName().stringValue();
        ClassDesc fieldType = field.fieldTypeSymbol();
        ClassDesc owner = plan.targetDesc;
        Consumer<CodeBuilder> body = cb -> {
            if (!fieldStatic) {
                cb.aload(cb.receiverSlot());
            }
            if (getter) {
                cb.fieldAccess(fieldStatic ? Opcode.GETSTATIC : Opcode.GETFIELD, owner, fieldName, fieldType);
                convert(cb, fieldType, valueType);
                cb.return_(TypeKind.from(valueType));
            } else {
                cb.loadLocal(TypeKind.from(valueType), cb.parameterSlot(0));
                convert(cb, valueType, fieldType);
                cb.fieldAccess(fieldStatic ? Opcode.PUTSTATIC : Opcode.PUTFIELD, owner, fieldName, fieldType);
                cb.return_();
            }
        };
        return new Result(flags, type, body, mutable);
    }

    private static Result invoker(MergePlan plan, MergePlan.Unit u, MethodModel m, String explicit, MethodTypeDesc type, int flags,
                                  String name) {
        List<ClassDesc> params = type.parameterList();
        ClassDesc ret = type.returnType();
        boolean constructor = explicit.equals("<init>");
        List<String> candidates = new ArrayList<>();
        if (!constructor && explicit.isEmpty()) {
            Matcher match = INVOKE.matcher(name);
            if (match.matches()) {
                candidates.add(decapitalize(match.group(2)));
                candidates.add(match.group(2));
            }
            candidates.add(name);
            Matcher factory = FACTORY.matcher(name);
            if (factory.matches()) {
                if (factory.group(2) != null) {
                    candidates.add(decapitalize(factory.group(2)));
                }
                constructor = findMethod(plan, candidates, params) == null;
            }
        } else if (!constructor) {
            candidates.add(explicit);
        }
        if (constructor) {
            return constructorInvoker(plan, u, name, type, flags, params, ret);
        }
        MethodModel target = findMethod(plan, candidates, params);
        if (target == null) {
            throw plan.error(u, name, "@Invoker target method " + candidates + " with these arguments not found in the target");
        }
        MethodTypeDesc targetType = target.methodTypeSymbol();
        ClassDesc targetRet = targetType.returnType();
        boolean targetStatic = target.flags().has(AccessFlag.STATIC);
        if (isStatic(flags) && !targetStatic) {
            throw plan.error(u, name, "static @Invoker cannot call instance method " + target.methodName().stringValue());
        }
        boolean voidRet = ret.equals(ConstantDescs.CD_void);
        if (!voidRet && targetRet.equals(ConstantDescs.CD_void) || !voidRet && !compatible(targetRet, ret)) {
            throw plan.error(u, name, "@Invoker return type " + ret.displayName() + " does not match " + targetRet.displayName());
        }
        String targetName = target.methodName().stringValue();
        boolean iface = plan.targetInterface;
        Opcode op = targetStatic ? Opcode.INVOKESTATIC : target.flags().has(AccessFlag.PRIVATE) ? Opcode.INVOKESPECIAL
                : iface ? Opcode.INVOKEINTERFACE : Opcode.INVOKEVIRTUAL;
        ClassDesc owner = plan.targetDesc;
        Consumer<CodeBuilder> body = cb -> {
            if (!targetStatic) {
                cb.aload(cb.receiverSlot());
            }
            for (int i = 0; i < params.size(); i++) {
                cb.loadLocal(TypeKind.from(params.get(i)), cb.parameterSlot(i));
            }
            cb.invoke(op, owner, targetName, targetType, iface);
            if (voidRet) {
                if (!targetRet.equals(ConstantDescs.CD_void)) {
                    if (TypeKind.from(targetRet).slotSize() == 2) {
                        cb.pop2();
                    } else {
                        cb.pop();
                    }
                }
                cb.return_();
            } else {
                convert(cb, targetRet, ret);
                cb.return_(TypeKind.from(ret));
            }
        };
        return new Result(flags, type, body, null);
    }

    private static Result constructorInvoker(MergePlan plan, MergePlan.Unit u, String name, MethodTypeDesc type, int flags,
                                             List<ClassDesc> params, ClassDesc ret) {
        MethodModel ctor = findMethod(plan, List.of("<init>"), params);
        if (ctor == null) {
            throw plan.error(u, name, "@Invoker constructor with these arguments not found in the target");
        }
        if (ret.isPrimitive()) {
            throw plan.error(u, name, "constructor @Invoker must return an object");
        }
        MethodTypeDesc ctorType = ctor.methodTypeSymbol();
        ClassDesc owner = plan.targetDesc;
        Consumer<CodeBuilder> body = cb -> {
            cb.new_(owner);
            cb.dup();
            for (int i = 0; i < params.size(); i++) {
                cb.loadLocal(TypeKind.from(params.get(i)), cb.parameterSlot(i));
            }
            cb.invokespecial(owner, "<init>", ctorType);
            cb.areturn();
        };
        return new Result(flags, type, body, null);
    }

    private static MethodModel findMethod(MergePlan plan, List<String> names, List<ClassDesc> params) {
        for (String n : names) {
            for (MethodModel t : plan.target.methods()) {
                if (t.methodName().equalsString(n) && t.methodTypeSymbol().parameterList().equals(params)) {
                    return t;
                }
            }
        }
        return null;
    }
}
