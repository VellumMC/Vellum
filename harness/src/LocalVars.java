import java.lang.classfile.Attributes;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.StackMapFrameInfo;
import java.lang.classfile.attribute.StackMapTableAttribute;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.MonitorInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.ThrowInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class LocalVars {
    record Local(int slot, ClassDesc type, String name, boolean arg, boolean receiver) {
    }

    private static final ClassDesc NULL = ClassDesc.of("vellum.Null");
    private static final ClassDesc HALF = ClassDesc.of("vellum.Half");

    private final List<CodeElement> els;
    private final List<ClassDesc[]> before = new ArrayList<>();
    private final List<int[]> lvtRanges = new ArrayList<>();
    private final List<LocalVariable> lvt = new ArrayList<>();
    private final int argSlots;
    private final Map<Integer, ClassDesc> argTypes = new HashMap<>();
    private final java.util.Set<Integer> hidden = new java.util.HashSet<>();
    private final boolean isStatic;
    private final ClassDesc owner;

    private LocalVars(MixinSpec.TargetMethod target, CodeModel code) {
        this.els = code.elementList();
        this.isStatic = target.isStatic();
        this.owner = target.owner();
        int slots = isStatic ? 0 : 1;
        for (ClassDesc p : target.type().parameterList()) {
            argTypes.put(slots, p);
            slots += TypeKind.from(p).slotSize();
        }
        this.argSlots = slots;
        Map<Label, Integer> labelIndex = new HashMap<>();
        for (int i = 0; i < els.size(); i++) {
            if (els.get(i) instanceof LabelTarget lt) {
                labelIndex.put(lt.label(), i);
            }
        }
        for (CodeElement e : els) {
            if (e instanceof LocalVariable v) {
                Integer s = labelIndex.get(v.startScope());
                Integer en = labelIndex.get(v.endScope());
                if (v.name().stringValue().startsWith(Sugar.SHARE_PREFIX)) {
                    hidden.add(v.slot());
                    continue;
                }
                lvt.add(v);
                lvtRanges.add(new int[]{s == null ? 0 : s, en == null ? els.size() : en});
            }
        }
        Map<Label, StackMapFrameInfo> frames = new HashMap<>();
        StackMapTableAttribute smt = code.findAttribute(Attributes.stackMapTable()).orElse(null);
        if (smt != null) {
            for (StackMapFrameInfo f : smt.entries()) {
                frames.put(f.target(), f);
            }
        }
        simulate(target, frames);
    }

    static LocalVars of(MixinSpec.TargetMethod target, CodeModel code) {
        return new LocalVars(target, code);
    }

    boolean hasNames() {
        return !lvt.isEmpty();
    }

    int argSlotCount() {
        return argSlots;
    }

    List<Local> at(int pos) {
        ClassDesc[] state = before.get(Math.min(pos, before.size() - 1));
        int effective = pos;
        while (effective < els.size() && !(els.get(effective) instanceof Instruction)) {
            effective++;
        }
        List<Local> out = new ArrayList<>();
        for (int slot = 0; slot < state.length; slot++) {
            ClassDesc t = state[slot];
            if (t == null || t == HALF || hidden.contains(slot)) {
                continue;
            }
            boolean receiver = !isStatic && slot == 0;
            boolean arg = slot < argSlots;
            String name = null;
            boolean known = false;
            boolean covered = false;
            LocalVariable fallback = null;
            for (int i = 0; i < lvt.size(); i++) {
                LocalVariable v = lvt.get(i);
                if (v.slot() != slot) {
                    continue;
                }
                known = true;
                int[] r = lvtRanges.get(i);
                if (r[0] <= effective && effective < r[1]) {
                    covered = true;
                    name = v.name().stringValue();
                    t = v.typeSymbol();
                    break;
                }
                if (v.typeSymbol().equals(t)) {
                    fallback = v;
                }
            }
            if (known && !covered && fallback != null && !arg) {
                name = fallback.name().stringValue();
                covered = true;
            }
            if (known && !covered && !arg) {
                continue;
            }
            if (arg && !covered && argTypes.containsKey(slot)) {
                t = argTypes.get(slot);
            }
            if (t == NULL) {
                t = ConstantDescs.CD_Object;
            }
            out.add(new Local(slot, t, name, arg, receiver));
        }
        return out;
    }

    private void simulate(MixinSpec.TargetMethod target, Map<Label, StackMapFrameInfo> frames) {
        List<ClassDesc> locals = new ArrayList<>();
        if (!isStatic) {
            locals.add(owner);
        }
        for (ClassDesc p : target.type().parameterList()) {
            TypeKind k = TypeKind.from(p);
            locals.add(widen(p));
            if (k.slotSize() == 2) {
                locals.add(HALF);
            }
        }
        List<ClassDesc> stack = new ArrayList<>();
        int width = locals.size();
        for (CodeElement e : els) {
            if (e instanceof LocalVariable v) {
                width = Math.max(width, v.slot() + 2);
            } else if (e instanceof LoadInstruction l) {
                width = Math.max(width, l.slot() + 2);
            } else if (e instanceof StoreInstruction s) {
                width = Math.max(width, s.slot() + 2);
            }
        }
        for (StackMapFrameInfo f : frames.values()) {
            int n = 0;
            for (var t : f.locals()) {
                n += t.tag() == 3 || t.tag() == 4 ? 2 : 1;
            }
            width = Math.max(width, n + 1);
        }
        while (locals.size() < width) {
            locals.add(null);
        }
        for (int i = 0; i < els.size(); i++) {
            CodeElement e = els.get(i);
            if (e instanceof LabelTarget lt && frames.containsKey(lt.label())) {
                StackMapFrameInfo f = frames.get(lt.label());
                for (int s = 0; s < locals.size(); s++) {
                    locals.set(s, null);
                }
                int s = 0;
                for (var t : f.locals()) {
                    ClassDesc c = convert(t);
                    if (s < locals.size()) {
                        locals.set(s, c);
                    }
                    s++;
                    if (t.tag() == 3 || t.tag() == 4) {
                        if (s < locals.size()) {
                            locals.set(s, HALF);
                        }
                        s++;
                    }
                }
                stack.clear();
                for (var t : f.stack()) {
                    ClassDesc c = convert(t);
                    stack.add(c);
                    if (t.tag() == 3 || t.tag() == 4) {
                        stack.add(HALF);
                    }
                }
            }
            before.add(locals.toArray(new ClassDesc[0]));
            if (e instanceof Instruction insn) {
                step(insn, locals, stack);
            }
        }
        before.add(locals.toArray(new ClassDesc[0]));
    }

    private ClassDesc convert(StackMapFrameInfo.VerificationTypeInfo t) {
        return switch (t.tag()) {
            case 0 -> null;
            case 1 -> ConstantDescs.CD_int;
            case 2 -> ConstantDescs.CD_float;
            case 3 -> ConstantDescs.CD_double;
            case 4 -> ConstantDescs.CD_long;
            case 5 -> NULL;
            case 6 -> owner;
            case 7 -> ((StackMapFrameInfo.ObjectVerificationTypeInfo) t).className().asSymbol();
            default -> ConstantDescs.CD_Object;
        };
    }

    private static ClassDesc widen(ClassDesc d) {
        if (d.isPrimitive()) {
            return switch (d.descriptorString()) {
                case "J" -> ConstantDescs.CD_long;
                case "D" -> ConstantDescs.CD_double;
                case "F" -> ConstantDescs.CD_float;
                default -> ConstantDescs.CD_int;
            };
        }
        return d;
    }

    private static ClassDesc kindType(TypeKind k) {
        return switch (k) {
            case LONG -> ConstantDescs.CD_long;
            case DOUBLE -> ConstantDescs.CD_double;
            case FLOAT -> ConstantDescs.CD_float;
            case REFERENCE -> ConstantDescs.CD_Object;
            default -> ConstantDescs.CD_int;
        };
    }

    private static boolean wide(ClassDesc t) {
        return ConstantDescs.CD_long.equals(t) || ConstantDescs.CD_double.equals(t);
    }

    private static void push(List<ClassDesc> stack, ClassDesc t) {
        stack.add(t);
        if (wide(t)) {
            stack.add(HALF);
        }
    }

    private static ClassDesc pop(List<ClassDesc> stack) {
        if (stack.isEmpty()) {
            return ConstantDescs.CD_Object;
        }
        ClassDesc top = stack.remove(stack.size() - 1);
        if (top == HALF && !stack.isEmpty()) {
            return stack.remove(stack.size() - 1);
        }
        return top;
    }

    private static void popN(List<ClassDesc> stack, int n) {
        for (int i = 0; i < n; i++) {
            pop(stack);
        }
    }

    private static void setLocal(List<ClassDesc> locals, int slot, ClassDesc t) {
        while (locals.size() <= slot + 1) {
            locals.add(null);
        }
        if (slot > 0 && wide(locals.get(slot - 1))) {
            locals.set(slot - 1, null);
        }
        locals.set(slot, t);
        if (wide(t)) {
            locals.set(slot + 1, HALF);
        }
    }

    private static ClassDesc constantType(ConstantDesc c) {
        if (c instanceof Integer) {
            return ConstantDescs.CD_int;
        } else if (c instanceof Long) {
            return ConstantDescs.CD_long;
        } else if (c instanceof Float) {
            return ConstantDescs.CD_float;
        } else if (c instanceof Double) {
            return ConstantDescs.CD_double;
        } else if (c instanceof String) {
            return ConstantDescs.CD_String;
        } else if (c instanceof ClassDesc) {
            return ConstantDescs.CD_Class;
        } else if (c instanceof MethodTypeDesc) {
            return ConstantDescs.CD_MethodType;
        } else if (c instanceof MethodHandleDesc) {
            return ConstantDescs.CD_MethodHandle;
        } else if (c instanceof DynamicConstantDesc<?> d) {
            return widen(d.constantType());
        }
        return ConstantDescs.CD_Object;
    }

    private void step(Instruction insn, List<ClassDesc> locals, List<ClassDesc> stack) {
        switch (insn) {
            case LoadInstruction l -> {
                ClassDesc t = l.slot() < locals.size() ? locals.get(l.slot()) : null;
                push(stack, l.typeKind() == TypeKind.REFERENCE ? (t == null ? ConstantDescs.CD_Object : t) : kindType(l.typeKind()));
            }
            case StoreInstruction s -> {
                ClassDesc t = pop(stack);
                setLocal(locals, s.slot(), s.typeKind() == TypeKind.REFERENCE ? t : kindType(s.typeKind()));
            }
            case ConstantInstruction c -> push(stack, c.opcode() == Opcode.ACONST_NULL ? NULL : constantType(c.constantValue()));
            case InvokeInstruction inv -> {
                MethodTypeDesc t = inv.typeSymbol();
                popN(stack, t.parameterCount());
                if (inv.opcode() != Opcode.INVOKESTATIC) {
                    pop(stack);
                }
                if (t.returnType() != ConstantDescs.CD_void) {
                    push(stack, widen(t.returnType()));
                }
            }
            case InvokeDynamicInstruction inv -> {
                MethodTypeDesc t = inv.typeSymbol();
                popN(stack, t.parameterCount());
                if (t.returnType() != ConstantDescs.CD_void) {
                    push(stack, widen(t.returnType()));
                }
            }
            case FieldInstruction f -> {
                switch (f.opcode()) {
                    case GETSTATIC -> push(stack, widen(f.typeSymbol()));
                    case GETFIELD -> {
                        pop(stack);
                        push(stack, widen(f.typeSymbol()));
                    }
                    case PUTSTATIC -> pop(stack);
                    default -> {
                        pop(stack);
                        pop(stack);
                    }
                }
            }
            case NewObjectInstruction n -> push(stack, n.className().asSymbol());
            case NewPrimitiveArrayInstruction n -> {
                pop(stack);
                push(stack, primitiveArray(n.typeKind()));
            }
            case NewReferenceArrayInstruction n -> {
                pop(stack);
                push(stack, n.componentType().asSymbol().arrayType());
            }
            case NewMultiArrayInstruction n -> {
                popN(stack, n.dimensions());
                push(stack, n.arrayType().asSymbol());
            }
            case TypeCheckInstruction t -> {
                pop(stack);
                push(stack, t.opcode() == Opcode.CHECKCAST ? t.type().asSymbol() : ConstantDescs.CD_int);
            }
            case ArrayLoadInstruction a -> {
                pop(stack);
                ClassDesc arr = pop(stack);
                if (a.typeKind() == TypeKind.REFERENCE) {
                    push(stack, arr != null && arr.isArray() ? arr.componentType() : ConstantDescs.CD_Object);
                } else {
                    push(stack, kindType(a.typeKind()));
                }
            }
            case ArrayStoreInstruction a -> popN(stack, 3);
            case OperatorInstruction o -> operator(o, stack);
            case StackInstruction s -> stackOp(s.opcode(), stack);
            case BranchInstruction b -> {
                switch (b.opcode()) {
                    case GOTO, GOTO_W -> {
                    }
                    case IF_ICMPEQ, IF_ICMPNE, IF_ICMPLT, IF_ICMPGE, IF_ICMPGT, IF_ICMPLE, IF_ACMPEQ, IF_ACMPNE -> popN(stack, 2);
                    default -> pop(stack);
                }
            }
            case LookupSwitchInstruction s -> pop(stack);
            case TableSwitchInstruction s -> pop(stack);
            case MonitorInstruction m -> pop(stack);
            case ReturnInstruction r -> stack.clear();
            case ThrowInstruction t -> stack.clear();
            default -> {
            }
        }
    }

    private static ClassDesc primitiveArray(TypeKind k) {
        return switch (k) {
            case BOOLEAN -> ConstantDescs.CD_boolean.arrayType();
            case BYTE -> ConstantDescs.CD_byte.arrayType();
            case CHAR -> ConstantDescs.CD_char.arrayType();
            case SHORT -> ConstantDescs.CD_short.arrayType();
            case INT -> ConstantDescs.CD_int.arrayType();
            case LONG -> ConstantDescs.CD_long.arrayType();
            case FLOAT -> ConstantDescs.CD_float.arrayType();
            default -> ConstantDescs.CD_double.arrayType();
        };
    }

    private static ClassDesc letterType(char c) {
        return switch (c) {
            case 'L' -> ConstantDescs.CD_long;
            case 'F' -> ConstantDescs.CD_float;
            case 'D' -> ConstantDescs.CD_double;
            default -> ConstantDescs.CD_int;
        };
    }

    private static void operator(OperatorInstruction o, List<ClassDesc> stack) {
        String n = o.opcode().name();
        if (n.equals("ARRAYLENGTH")) {
            pop(stack);
            push(stack, ConstantDescs.CD_int);
        } else if (n.contains("CMP")) {
            popN(stack, 2);
            push(stack, ConstantDescs.CD_int);
        } else if (n.length() == 3 && n.charAt(1) == '2') {
            pop(stack);
            push(stack, letterType(n.charAt(2)));
        } else if (n.endsWith("NEG")) {
            ClassDesc t = pop(stack);
            push(stack, t);
        } else {
            pop(stack);
            ClassDesc t = pop(stack);
            push(stack, t);
        }
    }

    private static void stackOp(Opcode op, List<ClassDesc> stack) {
        int n = stack.size();
        switch (op) {
            case POP -> popWords(stack, 1);
            case POP2 -> popWords(stack, 2);
            case DUP -> stack.add(stack.get(n - 1));
            case DUP_X1 -> stack.add(n - 2, stack.get(n - 1));
            case DUP_X2 -> stack.add(n - 3, stack.get(n - 1));
            case DUP2 -> {
                ClassDesc a = stack.get(n - 2);
                ClassDesc b = stack.get(n - 1);
                stack.add(a);
                stack.add(b);
            }
            case DUP2_X1 -> {
                ClassDesc a = stack.get(n - 2);
                ClassDesc b = stack.get(n - 1);
                stack.add(n - 3, b);
                stack.add(n - 3, a);
            }
            case DUP2_X2 -> {
                ClassDesc a = stack.get(n - 2);
                ClassDesc b = stack.get(n - 1);
                stack.add(n - 4, b);
                stack.add(n - 4, a);
            }
            case SWAP -> {
                ClassDesc a = stack.get(n - 2);
                stack.set(n - 2, stack.get(n - 1));
                stack.set(n - 1, a);
            }
            default -> {
            }
        }
    }

    private static void popWords(List<ClassDesc> stack, int words) {
        for (int i = 0; i < words && !stack.isEmpty(); i++) {
            stack.remove(stack.size() - 1);
        }
    }
}
