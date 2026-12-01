import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RedirectKind implements InjectionKind {
    @Override
    public int phase() {
        return 11;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.REDIRECT);
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, MixinSpec.Handler> replace = new HashMap<>();
        Set<Integer> drop = new HashSet<>();
        Map<Integer, MixinSpec.Handler> winners = new HashMap<>();
        Map<Integer, String> arrayModes = new HashMap<>();
        Map<Integer, ClassDesc> arrayTypes = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            for (MixinSpec.At at : h.ats()) {
                List<Integer> sites = CallSites.find(code, h, at);
                if (sites.isEmpty()) {
                    ctx.log.println("  redirect " + h.method().methodName().stringValue() + ": no " + at.value() + " site in " + target.name());
                }
                for (int idx : sites) {
                    int key = idx;
                    String arrayMode = arrayMode(at);
                    if (arrayMode != null && els.get(idx) instanceof FieldInstruction af) {
                        int op = arrayOp(els, idx, arrayMode);
                        if (op < 0) {
                            throw ctx.error(h, "no array " + arrayMode + " found after the redirected field access");
                        }
                        MixinSpec.Handler other = winners.get(op);
                        if (other != null && other != h) {
                            if (other.mixin().priority == h.mixin().priority) {
                                throw ctx.error(h, "redirect conflict with " + other.mixin().simpleName() + "#"
                                        + other.method().methodName().stringValue() + " on the same instruction");
                            }
                            continue;
                        }
                        if (other != h) {
                            winners.put(op, h);
                            Counting.add(ctx, h);
                        }
                        replace.put(op, h);
                        arrayModes.put(op, arrayMode);
                        arrayTypes.put(op, af.typeSymbol());
                        continue;
                    }
                    if (els.get(idx) instanceof FieldInstruction f) {
                        boolean isGet = f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.GETSTATIC;
                        if (isGet == h.method().methodTypeSymbol().returnType().equals(ConstantDescs.CD_void)) {
                            continue;
                        }
                    } else if (at.value().equals("NEW")) {
                        key = initIndex(els, idx);
                    }
                    MixinSpec.Handler other = winners.get(key);
                    if (other != null && other != h) {
                        if (other.mixin().priority == h.mixin().priority) {
                            throw ctx.error(h, "redirect conflict with " + other.mixin().simpleName() + "#"
                                    + other.method().methodName().stringValue() + " on the same instruction, both have priority "
                                    + h.mixin().priority);
                        }
                        continue;
                    }
                    if (other != h) {
                        winners.put(key, h);
                        Counting.add(ctx, h);
                    }
                    if (at.value().equals("NEW")) {
                        int init = initIndex(els, idx);
                        if (init < 0 || !(els.get(idx + 1) instanceof StackInstruction s && s.opcode() == Opcode.DUP)) {
                            throw ctx.error(h, "cannot find the constructor call of the redirected NEW");
                        }
                        drop.add(idx);
                        drop.add(idx + 1);
                        replace.put(init, h);
                    } else {
                        replace.put(idx, h);
                    }
                }
            }
        }
        if (replace.isEmpty()) {
            return null;
        }
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, Sugar.Plan> plans = new HashMap<>();
        for (Map.Entry<Integer, MixinSpec.Handler> e : replace.entrySet()) {
            plans.put(e.getKey(), session.plan(e.getValue(), e.getValue().method(), e.getKey()));
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            if (drop.contains(i)) {
                return;
            }
            MixinSpec.Handler h = replace.get(i);
            if (h == null) {
                cb.with(ce);
                return;
            }
            List<ClassDesc> operands = new ArrayList<>();
            ClassDesc produced = ConstantDescs.CD_void;
            if (arrayModes.containsKey(i)) {
                ClassDesc array = arrayTypes.get(i);
                operands.add(array);
                if (!arrayModes.get(i).equals("length")) {
                    operands.add(ConstantDescs.CD_int);
                }
                if (arrayModes.get(i).equals("set")) {
                    operands.add(array.componentType());
                } else {
                    produced = arrayModes.get(i).equals("length") ? ConstantDescs.CD_int : array.componentType();
                }
            } else if (ce instanceof InvokeInstruction inv) {
                if (inv.opcode() != Opcode.INVOKESTATIC && !inv.name().equalsString("<init>")) {
                    operands.add(inv.owner().asSymbol());
                }
                operands.addAll(inv.typeSymbol().parameterList());
                produced = inv.name().equalsString("<init>") ? inv.owner().asSymbol() : inv.typeSymbol().returnType();
            } else if (ce instanceof FieldInstruction f) {
                boolean isGet = f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.GETSTATIC;
                boolean handlerGets = !h.method().methodTypeSymbol().returnType().equals(ConstantDescs.CD_void);
                if (isGet != handlerGets) {
                    cb.with(ce);
                    return;
                }
                if (f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.PUTFIELD) {
                    operands.add(f.owner().asSymbol());
                }
                if (!isGet) {
                    operands.add(f.typeSymbol());
                } else {
                    produced = f.typeSymbol();
                }
            } else if (ce instanceof TypeCheckInstruction t) {
                operands.add(ConstantDescs.CD_Object);
                produced = t.opcode() == Opcode.INSTANCEOF ? ConstantDescs.CD_boolean : t.type().asSymbol();
            } else {
                throw ctx.error(h, "unsupported redirect site " + ce);
            }
            InsnOps.invokeHandler(cb, h, target, operands, plans.get(i));
            InsnOps.castResult(cb, h.method().methodTypeSymbol().returnType(), produced);
        });
    }

    static String arrayMode(MixinSpec.At at) {
        for (String a : at.args()) {
            if (a.startsWith("array=")) {
                return a.substring(6);
            }
        }
        return null;
    }

    static int arrayOp(List<CodeElement> els, int from, String mode) {
        for (int i = from + 1; i < els.size(); i++) {
            CodeElement e = els.get(i);
            boolean hit = switch (mode) {
                case "get" -> e instanceof java.lang.classfile.instruction.ArrayLoadInstruction;
                case "set" -> e instanceof java.lang.classfile.instruction.ArrayStoreInstruction;
                default -> e instanceof java.lang.classfile.instruction.OperatorInstruction o && o.opcode() == Opcode.ARRAYLENGTH;
            };
            if (hit) {
                return i;
            }
        }
        return -1;
    }

    static int initIndex(List<CodeElement> els, int newIndex) {
        int depth = 1;
        for (int i = newIndex + 1; i < els.size(); i++) {
            CodeElement e = els.get(i);
            if (e instanceof NewObjectInstruction) {
                depth++;
            } else if (e instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
}
