import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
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
import java.lang.classfile.instruction.SwitchCase;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.ThrowInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ConstantDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ExpressionFlow {
    static final class Node {
        final int index;
        final CodeElement insn;
        final List<Node> in = new ArrayList<>();
        int first;
        int last;
        boolean wide;
        Node ctor;

        Node(int index, CodeElement insn) {
            this.index = index;
            this.insn = insn;
            this.first = index;
            this.last = index;
        }

        boolean synthetic() {
            return insn == null;
        }
    }

    final List<Node> nodes = new ArrayList<>();

    private final List<Node> stack = new ArrayList<>();
    private final Map<Label, List<Node>> states = new HashMap<>();
    private boolean reachable = true;
    private final Map<Integer, Node> forwarded = new HashMap<>();
    private Set<Integer> spills = Set.of();

    static ExpressionFlow build(List<CodeElement> els) {
        ExpressionFlow f = new ExpressionFlow();
        Set<Label> handlers = new HashSet<>();
        for (CodeElement e : els) {
            if (e instanceof ExceptionCatch ec) {
                handlers.add(ec.handler());
            }
        }
        f.spills = spillStores(els);
        for (int i = 0; i < els.size(); i++) {
            CodeElement e = els.get(i);
            if (e instanceof LabelTarget lt) {
                f.label(lt.label(), i, handlers.contains(lt.label()));
            } else if (e instanceof Instruction) {
                f.step(i, e);
            }
        }
        return f;
    }

    private static Set<Integer> spillStores(List<CodeElement> els) {
        Set<Integer> out = new HashSet<>();
        List<Integer> run = new ArrayList<>();
        for (int i = 0; i <= els.size(); i++) {
            CodeElement e = i < els.size() ? els.get(i) : null;
            if (e instanceof StoreInstruction) {
                run.add(i);
            } else if (e instanceof Instruction || e == null || e instanceof LabelTarget) {
                if (run.size() >= 2) {
                    out.addAll(run);
                }
                run.clear();
            }
        }
        return out;
    }

    private Node pop() {
        if (stack.isEmpty()) {
            Node unknown = new Node(-1, null);
            unknown.first = Integer.MAX_VALUE;
            return unknown;
        }
        return stack.remove(stack.size() - 1);
    }

    private static boolean isWide(TypeKind k) {
        return k == TypeKind.LONG || k == TypeKind.DOUBLE;
    }

    private static boolean isWide(java.lang.constant.ClassDesc d) {
        return d.descriptorString().equals("J") || d.descriptorString().equals("D");
    }

    private void label(Label l, int index, boolean handler) {
        forwarded.clear();
        List<Node> recorded = states.get(l);
        if (handler) {
            stack.clear();
            Node ex = new Node(index, null);
            stack.add(ex);
            reachable = true;
            return;
        }
        if (!reachable) {
            stack.clear();
            if (recorded != null) {
                stack.addAll(recorded);
            }
            reachable = true;
        } else if (recorded != null) {
            merge(stack, recorded, index);
        }
    }

    private static void merge(List<Node> into, List<Node> other, int index) {
        int n = Math.min(into.size(), other.size());
        int base = into.size() - n;
        int otherBase = other.size() - n;
        for (int i = 0; i < n; i++) {
            Node a = into.get(base + i);
            Node b = other.get(otherBase + i);
            if (a != b) {
                Node phi = new Node(index, null);
                phi.in.add(a);
                phi.in.add(b);
                phi.first = Math.min(a.first, b.first);
                phi.wide = a.wide;
                into.set(base + i, phi);
            }
        }
    }

    private void record(Label target) {
        List<Node> copy = new ArrayList<>(stack);
        List<Node> existing = states.get(target);
        if (existing == null) {
            states.put(target, copy);
        } else {
            merge(existing, copy, -1);
        }
    }

    private Node make(int index, CodeElement e, int pops, boolean pushes, boolean wide) {
        Node n = new Node(index, e);
        Node[] popped = new Node[pops];
        for (int i = pops - 1; i >= 0; i--) {
            popped[i] = pop();
        }
        for (Node p : popped) {
            n.in.add(p);
            n.first = Math.min(n.first, p.first);
        }
        n.wide = wide;
        nodes.add(n);
        if (pushes) {
            stack.add(n);
        }
        return n;
    }

    private void step(int i, CodeElement e) {
        if (e instanceof ConstantInstruction ci) {
            ConstantDesc v = ci.constantValue();
            make(i, e, 0, true, v instanceof Long || v instanceof Double);
        } else if (e instanceof LoadInstruction l) {
            if (forwarded.containsKey(l.slot())) {
                stack.add(forwarded.get(l.slot()));
            } else {
                make(i, e, 0, true, isWide(l.typeKind()));
            }
        } else if (e instanceof StoreInstruction st) {
            if (spills.contains(i) || forwarded.containsKey(st.slot())) {
                forwarded.put(st.slot(), pop());
            } else {
                make(i, e, 1, false, false);
            }
        } else if (e instanceof IncrementInstruction) {
            make(i, e, 0, false, false);
        } else if (e instanceof ArrayLoadInstruction a) {
            make(i, e, 2, true, isWide(a.typeKind()));
        } else if (e instanceof ArrayStoreInstruction) {
            make(i, e, 3, false, false);
        } else if (e instanceof OperatorInstruction op) {
            String name = op.opcode().name();
            boolean unary = name.endsWith("NEG") || name.equals("ARRAYLENGTH");
            boolean cmp = name.endsWith("CMP") || name.startsWith("FCMP") || name.startsWith("DCMP");
            boolean wide = !cmp && !name.equals("ARRAYLENGTH") && (name.startsWith("L") || name.startsWith("D"));
            make(i, e, unary ? 1 : 2, true, wide);
        } else if (e instanceof ConvertInstruction c) {
            make(i, e, 1, true, isWide(c.toType()));
        } else if (e instanceof StackInstruction s) {
            stackOp(s.opcode());
        } else if (e instanceof FieldInstruction f) {
            boolean get = f.opcode() == Opcode.GETFIELD || f.opcode() == Opcode.GETSTATIC;
            int pops = switch (f.opcode()) {
                case GETSTATIC -> 0;
                case GETFIELD, PUTSTATIC -> 1;
                default -> 2;
            };
            make(i, e, pops, get, isWide(f.typeSymbol()));
        } else if (e instanceof InvokeInstruction inv) {
            invoke(i, inv);
        } else if (e instanceof InvokeDynamicInstruction d) {
            var type = d.typeSymbol();
            make(i, e, type.parameterCount(), !type.returnType().descriptorString().equals("V"), isWide(type.returnType()));
        } else if (e instanceof NewObjectInstruction) {
            make(i, e, 0, true, false);
        } else if (e instanceof NewPrimitiveArrayInstruction || e instanceof NewReferenceArrayInstruction) {
            make(i, e, 1, true, false);
        } else if (e instanceof NewMultiArrayInstruction m) {
            make(i, e, m.dimensions(), true, false);
        } else if (e instanceof TypeCheckInstruction) {
            make(i, e, 1, true, false);
        } else if (e instanceof BranchInstruction b) {
            Opcode op = b.opcode();
            if (op == Opcode.GOTO || op == Opcode.GOTO_W) {
                record(b.target());
                reachable = false;
            } else {
                boolean two = op.name().startsWith("IF_");
                make(i, e, two ? 2 : 1, false, false);
                record(b.target());
            }
        } else if (e instanceof TableSwitchInstruction t) {
            make(i, e, 1, false, false);
            record(t.defaultTarget());
            for (SwitchCase c : t.cases()) {
                record(c.target());
            }
            reachable = false;
        } else if (e instanceof LookupSwitchInstruction t) {
            make(i, e, 1, false, false);
            record(t.defaultTarget());
            for (SwitchCase c : t.cases()) {
                record(c.target());
            }
            reachable = false;
        } else if (e instanceof ReturnInstruction r) {
            make(i, e, r.typeKind() == TypeKind.VOID ? 0 : 1, false, false);
            reachable = false;
        } else if (e instanceof ThrowInstruction) {
            make(i, e, 1, false, false);
            reachable = false;
        } else if (e instanceof MonitorInstruction) {
            make(i, e, 1, false, false);
        }
    }

    private void invoke(int i, InvokeInstruction inv) {
        var type = inv.typeSymbol();
        int pops = type.parameterCount() + (inv.opcode() == Opcode.INVOKESTATIC ? 0 : 1);
        boolean ctor = inv.name().equalsString("<init>");
        if (inv.opcode() == Opcode.INVOKESTATIC && inv.name().stringValue().startsWith("vellum$") && type.parameterCount() > 0
                && !type.returnType().descriptorString().equals("V") && type.returnType().equals(type.parameterType(0))) {
            Node[] args = new Node[pops];
            for (int k = pops - 1; k >= 0; k--) {
                args[k] = pop();
            }
            stack.add(args[0]);
            return;
        }
        if (!ctor) {
            make(i, inv, pops, !type.returnType().descriptorString().equals("V"), isWide(type.returnType()));
            return;
        }
        Node[] popped = new Node[pops];
        for (int k = pops - 1; k >= 0; k--) {
            popped[k] = pop();
        }
        Node receiver = popped[0];
        if (receiver.insn instanceof NewObjectInstruction) {
            receiver.ctor = new Node(i, inv);
            receiver.last = i;
            for (int k = 1; k < pops; k++) {
                receiver.in.add(popped[k]);
                receiver.first = Math.min(receiver.first, popped[k].first);
            }
            return;
        }
        Node n = new Node(i, inv);
        for (Node p : popped) {
            n.in.add(p);
            n.first = Math.min(n.first, p.first);
        }
        nodes.add(n);
    }

    private void stackOp(Opcode op) {
        switch (op) {
            case POP -> pop();
            case POP2 -> {
                Node v = pop();
                if (!v.wide) {
                    pop();
                }
            }
            case DUP -> {
                Node v = pop();
                stack.add(v);
                stack.add(v);
            }
            case DUP_X1 -> {
                Node v1 = pop();
                Node v2 = pop();
                push(v1, v2, v1);
            }
            case DUP_X2 -> {
                Node v1 = pop();
                Node v2 = pop();
                if (v2.wide) {
                    push(v1, v2, v1);
                } else {
                    Node v3 = pop();
                    push(v1, v3, v2, v1);
                }
            }
            case DUP2 -> {
                Node v1 = pop();
                if (v1.wide) {
                    push(v1, v1);
                } else {
                    Node v2 = pop();
                    push(v2, v1, v2, v1);
                }
            }
            case DUP2_X1 -> {
                Node v1 = pop();
                if (v1.wide) {
                    Node v2 = pop();
                    push(v1, v2, v1);
                } else {
                    Node v2 = pop();
                    Node v3 = pop();
                    push(v2, v1, v3, v2, v1);
                }
            }
            case DUP2_X2 -> {
                Node v1 = pop();
                if (v1.wide) {
                    Node v2 = pop();
                    if (v2.wide) {
                        push(v1, v2, v1);
                    } else {
                        Node v3 = pop();
                        push(v1, v3, v2, v1);
                    }
                } else {
                    Node v2 = pop();
                    Node v3 = pop();
                    if (v3.wide) {
                        push(v2, v1, v3, v2, v1);
                    } else {
                        Node v4 = pop();
                        push(v2, v1, v4, v3, v2, v1);
                    }
                }
            }
            case SWAP -> {
                Node v1 = pop();
                Node v2 = pop();
                push(v1, v2);
            }
            default -> {
            }
        }
    }

    private void push(Node... values) {
        for (Node v : values) {
            stack.add(v);
        }
    }
}
