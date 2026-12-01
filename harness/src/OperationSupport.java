import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class OperationSupport {
    private OperationSupport() {
    }

    static final ClassDesc OPERATION = ClassDesc.of("com.llamalad7.mixinextras.injector.wrapoperation.Operation");
    static final ClassDesc LAMBDA_FACTORY = ClassDesc.of("java.lang.invoke.LambdaMetafactory");

    record Info(int index, List<ClassDesc> operands, ClassDesc result, CodeElement element, Set<Integer> drop, boolean negate,
                CodeElement prefix) {
        Info(int index, List<ClassDesc> operands, ClassDesc result, CodeElement element, Set<Integer> drop) {
            this(index, operands, result, element, drop, false, null);
        }

        Info negated(boolean negate) {
            return new Info(index, operands, result, element, drop, negate, prefix);
        }
    }

    static Info describe(List<CodeElement> els, int idx) {
        CodeElement e = els.get(idx);
        if (e instanceof InvokeInstruction inv) {
            List<ClassDesc> ops = new ArrayList<>();
            if (inv.opcode() != Opcode.INVOKESTATIC) {
                ops.add(inv.owner().asSymbol());
            }
            ops.addAll(inv.typeSymbol().parameterList());
            return new Info(idx, ops, inv.typeSymbol().returnType(), e, Set.of());
        }
        if (e instanceof FieldInstruction f) {
            List<ClassDesc> ops = new ArrayList<>();
            boolean get = f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.GETSTATIC;
            if (f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.PUTFIELD) {
                ops.add(f.owner().asSymbol());
            }
            if (!get) {
                ops.add(f.typeSymbol());
            }
            return new Info(idx, ops, get ? f.typeSymbol() : ConstantDescs.CD_void, e, Set.of());
        }
        if (e instanceof NewObjectInstruction n) {
            int init = RedirectKind.initIndex(els, idx);
            if (init < 0 || !(els.get(idx + 1) instanceof StackInstruction s && s.opcode() == Opcode.DUP)) {
                throw new MixinSpec.MixinError("cannot find the constructor call of NEW " + n.className().asInternalName());
            }
            InvokeInstruction ctor = (InvokeInstruction) els.get(init);
            return new Info(init, new ArrayList<>(ctor.typeSymbol().parameterList()), n.className().asSymbol(), ctor, Set.of(idx, idx + 1));
        }
        if (e instanceof TypeCheckInstruction t) {
            ClassDesc result = t.opcode() == Opcode.INSTANCEOF ? ConstantDescs.CD_boolean : t.type().asSymbol();
            return new Info(idx, List.of(ConstantDescs.CD_Object), result, e, Set.of());
        }
        if (e instanceof OperatorInstruction op && op.opcode() != Opcode.ARRAYLENGTH) {
            return operator(idx, op);
        }
        if (e instanceof ConvertInstruction c) {
            return new Info(idx, List.of(descOf(c.fromType())), descOf(c.toType()), e, Set.of());
        }
        if (e instanceof ConstantInstruction ci) {
            return new Info(idx, List.of(), ModifyConstantKind.typeOf(ci.constantValue()), e, Set.of());
        }
        if (e instanceof BranchInstruction br && br.opcode() != Opcode.GOTO && br.opcode() != Opcode.GOTO_W) {
            return branch(els, idx, br);
        }
        throw new MixinSpec.MixinError("unsupported injection site " + e);
    }

    private static Info branch(List<CodeElement> els, int idx, BranchInstruction br) {
        String name = br.opcode().name();
        if (name.startsWith("IF_ICMP")) {
            return new Info(idx, List.of(ConstantDescs.CD_int, ConstantDescs.CD_int), ConstantDescs.CD_boolean, br, Set.of());
        }
        if (name.startsWith("IF_ACMP")) {
            return new Info(idx, List.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object), ConstantDescs.CD_boolean, br, Set.of());
        }
        if (name.equals("IFNULL") || name.equals("IFNONNULL")) {
            return new Info(idx, List.of(ConstantDescs.CD_Object), ConstantDescs.CD_boolean, br, Set.of());
        }
        if (idx > 0 && els.get(idx - 1) instanceof OperatorInstruction cmp && cmp.opcode().name().contains("CMP")) {
            ClassDesc t = operator(idx - 1, cmp).operands().get(0);
            return new Info(idx, List.of(t, t), ConstantDescs.CD_boolean, br, Set.of(idx - 1), false, cmp);
        }
        return new Info(idx, List.of(ConstantDescs.CD_int), ConstantDescs.CD_boolean, br, Set.of());
    }

    static void branchValue(CodeBuilder cb, BranchInstruction br, boolean negate) {
        Label jump = cb.newLabel();
        Label end = cb.newLabel();
        cb.branch(br.opcode(), jump);
        cb.loadConstant(negate ? 1 : 0);
        cb.goto_(end);
        cb.labelBinding(jump);
        cb.loadConstant(negate ? 0 : 1);
        cb.labelBinding(end);
    }

    static void branchJump(CodeBuilder cb, BranchInstruction br, boolean negate) {
        cb.branch(negate ? Opcode.IFEQ : Opcode.IFNE, br.target());
    }

    static ClassDesc descOf(TypeKind k) {
        return switch (k) {
            case INT, BOOLEAN -> ConstantDescs.CD_int;
            case BYTE -> ConstantDescs.CD_byte;
            case SHORT -> ConstantDescs.CD_short;
            case CHAR -> ConstantDescs.CD_char;
            case LONG -> ConstantDescs.CD_long;
            case FLOAT -> ConstantDescs.CD_float;
            case DOUBLE -> ConstantDescs.CD_double;
            case VOID -> ConstantDescs.CD_void;
            default -> ConstantDescs.CD_Object;
        };
    }

    private static Info operator(int idx, OperatorInstruction op) {
        String name = op.opcode().name();
        ClassDesc t = switch (name.charAt(0)) {
            case 'L' -> ConstantDescs.CD_long;
            case 'F' -> ConstantDescs.CD_float;
            case 'D' -> ConstantDescs.CD_double;
            default -> ConstantDescs.CD_int;
        };
        if (name.contains("CMP")) {
            return new Info(idx, List.of(t, t), ConstantDescs.CD_int, op, Set.of());
        }
        if (name.endsWith("NEG")) {
            return new Info(idx, List.of(t), t, op, Set.of());
        }
        if (name.endsWith("SHL") || name.endsWith("SHR")) {
            return new Info(idx, List.of(t, ConstantDescs.CD_int), t, op, Set.of());
        }
        return new Info(idx, List.of(t, t), t, op, Set.of());
    }

    static Info describeValue(List<CodeElement> els, int idx) {
        CodeElement e = els.get(idx);
        if (e instanceof java.lang.classfile.instruction.InvokeDynamicInstruction d) {
            return new Info(idx, d.typeSymbol().parameterList(), d.typeSymbol().returnType(), e, Set.of());
        }
        if (e instanceof LoadInstruction l) {
            return new Info(idx, List.of(), descOf(l.typeKind()), e, Set.of());
        }
        if (e instanceof BranchInstruction br && br.opcode() != Opcode.GOTO && br.opcode() != Opcode.GOTO_W) {
            return new Info(idx, List.of(), ConstantDescs.CD_boolean, e, Set.of());
        }
        if (e instanceof FieldInstruction f && (f.opcode() == Opcode.PUTFIELD || f.opcode() == Opcode.PUTSTATIC)) {
            return new Info(idx, List.of(), f.typeSymbol(), e, Set.of());
        }
        if (e instanceof ArrayLoadInstruction a) {
            return new Info(idx, List.of(), descOf(a.typeKind()), e, Set.of());
        }
        if (e instanceof OperatorInstruction op && op.opcode() == Opcode.ARRAYLENGTH) {
            return new Info(idx, List.of(), ConstantDescs.CD_int, e, Set.of());
        }
        if (e instanceof NewPrimitiveArrayInstruction p) {
            return new Info(idx, List.of(), descOf(p.typeKind()).arrayType(), e, Set.of());
        }
        if (e instanceof NewReferenceArrayInstruction r) {
            return new Info(idx, List.of(), r.componentType().asSymbol().arrayType(), e, Set.of());
        }
        return describe(els, idx);
    }

    static void pushOperation(CodeBuilder cb, ClassDesc owner, String implName, boolean captureThis) {
        MethodTypeDesc sam = MethodTypeDesc.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object.arrayType());
        indy(cb, captureThis ? DirectMethodHandleDesc.Kind.SPECIAL : DirectMethodHandleDesc.Kind.STATIC, owner, implName, sam,
                captureThis ? MethodTypeDesc.of(OPERATION, owner) : MethodTypeDesc.of(OPERATION));
    }

    static MethodTypeDesc implType(List<ClassDesc> extras) {
        List<ClassDesc> params = new ArrayList<>(extras);
        params.add(ConstantDescs.CD_Object.arrayType());
        return MethodTypeDesc.of(ConstantDescs.CD_Object, params);
    }

    static void pushOperation(CodeBuilder cb, ClassDesc owner, String implName, boolean captureThis, List<ClassDesc> extras,
                              Runnable pushExtras) {
        List<ClassDesc> captured = new ArrayList<>();
        if (captureThis) {
            cb.aload(0);
            captured.add(owner);
        }
        pushExtras.run();
        captured.addAll(extras);
        indy(cb, captureThis ? DirectMethodHandleDesc.Kind.SPECIAL : DirectMethodHandleDesc.Kind.STATIC, owner, implName, implType(extras),
                MethodTypeDesc.of(OPERATION, captured));
    }

    static MethodTypeDesc linkType(MixinSpec.TargetMethod target, List<ClassDesc> extras) {
        List<ClassDesc> params = new ArrayList<>(target.type().parameterList());
        params.addAll(extras);
        params.add(ConstantDescs.CD_Object.arrayType());
        return MethodTypeDesc.of(ConstantDescs.CD_Object, params);
    }

    static List<ClassDesc> sugarTypes(MixinSpec.Handler h) {
        List<ClassDesc> all = h.method().methodTypeSymbol().parameterList();
        return all.subList(Sugar.leading(h.method()), all.size());
    }

    static void pushLink(CodeBuilder cb, MixinSpec.TargetMethod target, String implName, List<ClassDesc> extras, Runnable pushExtras) {
        List<ClassDesc> captured = new ArrayList<>();
        if (!target.isStatic()) {
            cb.aload(0);
            captured.add(target.owner());
        }
        InsnOps.loadTargetArgs(cb, target);
        captured.addAll(target.type().parameterList());
        pushExtras.run();
        captured.addAll(extras);
        indy(cb, target.isStatic() ? DirectMethodHandleDesc.Kind.STATIC : DirectMethodHandleDesc.Kind.SPECIAL, target.owner(), implName,
                linkType(target, extras), MethodTypeDesc.of(OPERATION, captured));
    }

    private static void indy(CodeBuilder cb, DirectMethodHandleDesc.Kind kind, ClassDesc owner, String implName, MethodTypeDesc implType,
                             MethodTypeDesc invocation) {
        MethodTypeDesc sam = MethodTypeDesc.of(ConstantDescs.CD_Object, ConstantDescs.CD_Object.arrayType());
        DirectMethodHandleDesc impl = MethodHandleDesc.ofMethod(kind, owner, implName, implType);
        DirectMethodHandleDesc bootstrap = MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC, LAMBDA_FACTORY, "metafactory",
                MethodTypeDesc.of(ConstantDescs.CD_CallSite, ConstantDescs.CD_MethodHandles_Lookup, ConstantDescs.CD_String,
                        ConstantDescs.CD_MethodType, ConstantDescs.CD_MethodType, ConstantDescs.CD_MethodHandle, ConstantDescs.CD_MethodType));
        cb.invokedynamic(DynamicCallSiteDesc.of(bootstrap, "call", invocation, sam, impl, sam));
    }

    static void defineLinkMethod(ClassBuilder cb, String name, MixinSpec.TargetMethod target, MixinSpec.Handler h, OperationSupport.Info info,
                                 String inner, boolean innerIsLink, List<ClassDesc> extras, int extraFrom, int extraTo) {
        int flags = AccessFlag.PRIVATE.mask() | AccessFlag.SYNTHETIC.mask() | (target.isStatic() ? AccessFlag.STATIC.mask() : 0);
        cb.withMethod(name, linkType(target, extras), flags, mb -> mb.withCode(code -> {
            int args = target.isStatic() ? 0 : 1;
            for (ClassDesc p : target.type().parameterList()) {
                args += TypeKind.from(p).slotSize();
            }
            int[] extraSlots = new int[extras.size()];
            for (int i = 0; i < extras.size(); i++) {
                extraSlots[i] = args;
                args += TypeKind.from(extras.get(i)).slotSize();
            }
            for (int i = 0; i < info.operands().size(); i++) {
                code.aload(args);
                code.loadConstant(i);
                code.aaload();
                InsnOps.unbox(code, info.operands().get(i));
            }
            if (innerIsLink) {
                pushLink(code, target, inner, extras, () -> InsnOps.reload(code, extras, extraSlots));
            } else {
                pushOperation(code, target.owner(), inner, false);
            }
            List<ClassDesc> operands = new ArrayList<>(info.operands());
            operands.add(OPERATION);
            InsnOps.invokeHandler(code, h, target, operands, b -> InsnOps.reload(b, extras.subList(extraFrom, extraTo),
                    java.util.Arrays.copyOfRange(extraSlots, extraFrom, extraTo)), b -> {
            });
            finish(code, h.method().methodTypeSymbol().returnType());
        }));
    }

    static boolean viaThis(Info info, ClassDesc self) {
        return info.element() instanceof InvokeInstruction inv && inv.opcode() != Opcode.INVOKESTATIC
                && inv.owner().asInternalName().equals(self.descriptorString().substring(1, self.descriptorString().length() - 1))
                && inv.name().stringValue().startsWith("vellum$");
    }

    // "captured" are values the site passes on top of the operation's own arguments, such as a redirect handler's sugar.
    static void defineSiteMethod(ClassBuilder cb, String name, Info info, ClassDesc self, List<ClassDesc> captured) {
        MethodTypeDesc type = implType(captured);
        boolean viaThis = viaThis(info, self);
        int flags = AccessFlag.PRIVATE.mask() | (viaThis ? 0 : AccessFlag.STATIC.mask()) | AccessFlag.SYNTHETIC.mask();
        cb.withMethod(name, type, flags, mb -> mb.withCode(code -> {
            CodeElement e = info.element();
            if (e instanceof InvokeInstruction inv && inv.name().equalsString("<init>")) {
                ClassDesc made = info.result();
                code.new_(made);
                code.dup();
            }
            if (viaThis) {
                code.aload(0);
            }
            int[] capturedSlots = new int[captured.size()];
            int array = viaThis ? 1 : 0;
            for (int i = 0; i < captured.size(); i++) {
                capturedSlots[i] = array;
                array += TypeKind.from(captured.get(i)).slotSize();
            }
            for (int i = viaThis ? 1 : 0; i < info.operands().size(); i++) {
                code.aload(array);
                code.loadConstant(viaThis ? i - 1 : i);
                code.aaload();
                InsnOps.unbox(code, info.operands().get(i));
                if (i == 0 && e instanceof InvokeInstruction sp && sp.opcode() == Opcode.INVOKESPECIAL && !sp.name().equalsString("<init>")) {
                    code.checkcast(self);
                }
            }
            InsnOps.reload(code, captured, capturedSlots);
            if (e instanceof InvokeInstruction inv) {
                code.invoke(inv.opcode(), inv.owner().asSymbol(), inv.name().stringValue(), inv.typeSymbol(), inv.isInterface());
                if (inv.name().equalsString("<init>")) {
                    code.areturn();
                    return;
                }
                finish(code, inv.typeSymbol().returnType());
            } else if (e instanceof FieldInstruction f) {
                code.fieldAccess(f.opcode(), f.owner().asSymbol(), f.name().stringValue(), f.typeSymbol());
                boolean get = f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.GETSTATIC;
                finish(code, get ? f.typeSymbol() : ConstantDescs.CD_void);
            } else if (e instanceof BranchInstruction br) {
                if (info.prefix() != null) {
                    code.with(info.prefix());
                }
                branchValue(code, br, info.negate());
                finish(code, ConstantDescs.CD_boolean);
            } else if (e instanceof TypeCheckInstruction || e instanceof OperatorInstruction || e instanceof ConvertInstruction) {
                code.with(e);
                finish(code, info.result());
            } else {
                throw new MixinSpec.MixinError("unsupported operation site " + e);
            }
        }));
    }

    static void finish(CodeBuilder code, ClassDesc result) {
        if (result.equals(ConstantDescs.CD_void)) {
            code.aconst_null();
        } else {
            InsnOps.box(code, result);
        }
        code.areturn();
    }
}
