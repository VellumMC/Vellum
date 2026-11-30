import java.lang.classfile.Annotation;
import java.lang.classfile.Attribute;
import java.lang.classfile.ClassFileElement;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldBuilder;
import java.lang.classfile.FieldElement;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.MethodBuilder;
import java.lang.classfile.MethodElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.AccessFlags;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class MergeCode {
    private MergeCode() {
    }

    static boolean isMixinAnnotation(Annotation a) {
        String d = a.className().stringValue();
        return d.startsWith("Lorg/spongepowered/asm/mixin/") || d.startsWith("Lcom/llamalad7/mixinextras/");
    }

    private static List<Annotation> kept(List<Annotation> in) {
        List<Annotation> out = new ArrayList<>();
        for (Annotation a : in) {
            if (!isMixinAnnotation(a)) {
                out.add(a);
            }
        }
        return out;
    }

    static void copyMethodAttributes(MethodModel src, MethodBuilder mb) {
        for (MethodElement e : src) {
            if (e instanceof AccessFlags || e instanceof CodeModel) {
                continue;
            }
            if (e instanceof RuntimeVisibleAnnotationsAttribute a) {
                List<Annotation> list = kept(a.annotations());
                if (!list.isEmpty()) {
                    mb.with(RuntimeVisibleAnnotationsAttribute.of(list));
                }
            } else if (e instanceof RuntimeInvisibleAnnotationsAttribute a) {
                List<Annotation> list = kept(a.annotations());
                if (!list.isEmpty()) {
                    mb.with(RuntimeInvisibleAnnotationsAttribute.of(list));
                }
            } else {
                mb.with(e);
            }
        }
    }

    static void copyFieldAttributes(FieldModel src, FieldBuilder fb) {
        for (FieldElement e : src) {
            if (e instanceof AccessFlags) {
                continue;
            }
            if (e instanceof RuntimeVisibleAnnotationsAttribute a) {
                List<Annotation> list = kept(a.annotations());
                if (!list.isEmpty()) {
                    fb.with(RuntimeVisibleAnnotationsAttribute.of(list));
                }
            } else if (e instanceof RuntimeInvisibleAnnotationsAttribute a) {
                List<Annotation> list = kept(a.annotations());
                if (!list.isEmpty()) {
                    fb.with(RuntimeInvisibleAnnotationsAttribute.of(list));
                }
            } else {
                fb.with(e);
            }
        }
    }

    static int afterSuperCall(List<CodeElement> els) {
        int depth = 0;
        for (int i = 0; i < els.size(); i++) {
            CodeElement e = els.get(i);
            if (e instanceof NewObjectInstruction) {
                depth++;
            } else if (e instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")) {
                if (depth > 0) {
                    depth--;
                } else {
                    return i + 1;
                }
            }
        }
        return els.size();
    }

    private static boolean isThrowable(String internalName) {
        return internalName.startsWith("java/") && (internalName.endsWith("Error") || internalName.endsWith("Exception"));
    }

    static int initializerEnd(List<CodeElement> els, int start) {
        for (int i = start; i < els.size(); i++) {
            if (els.get(i) instanceof NewObjectInstruction n && isThrowable(n.className().asInternalName())) {
                return i;
            }
        }
        return els.size();
    }

    static int lastReturn(List<CodeElement> els) {
        for (int i = els.size() - 1; i >= 0; i--) {
            if (els.get(i) instanceof ReturnInstruction) {
                return i;
            }
        }
        return -1;
    }

    static boolean hasInitializer(CodeModel code, boolean afterSuper) {
        List<CodeElement> els = code.elementList();
        int start = afterSuper ? afterSuperCall(els) : 0;
        int last = lastReturn(els);
        int end = afterSuper ? initializerEnd(els, start) : els.size();
        for (int i = start; i < end; i++) {
            if (els.get(i) instanceof Instruction && i != last) {
                return true;
            }
        }
        return false;
    }

    static void copy(CodeModel src, CodeBuilder cb, MergeMap map) {
        new Copier(cb, map, 0, 0).run(src.elementList(), 0, false);
    }

    static void inline(CodeModel src, CodeBuilder cb, MergeMap map, boolean afterSuper, int slotBase) {
        List<CodeElement> els = src.elementList();
        new Copier(cb, map, slotBase, afterSuper ? 1 : 0).run(els, afterSuper ? afterSuperCall(els) : 0, true);
    }

    private static final class Copier {
        final CodeBuilder cb;
        final MergeMap map;
        final int slotBase;
        final int firstShifted;
        final Map<Label, Label> labels = new HashMap<>();

        Copier(CodeBuilder cb, MergeMap map, int slotBase, int firstShifted) {
            this.cb = cb;
            this.map = map;
            this.slotBase = slotBase;
            this.firstShifted = firstShifted;
        }

        void run(List<CodeElement> els, int start, boolean inline) {
            int last = inline ? lastReturn(els) : -1;
            Label end = inline ? cb.newLabel() : null;
            int limit = inline && firstShifted > 0 ? initializerEnd(els, start) : els.size();
            for (int i = start; i < limit; i++) {
                CodeElement e = els.get(i);
                if (inline && e instanceof ReturnInstruction) {
                    if (i != last) {
                        cb.goto_(end);
                    }
                    continue;
                }
                emit(e);
            }
            if (inline) {
                cb.labelBinding(end);
            }
        }

        Label label(Label l) {
            return labels.computeIfAbsent(l, k -> cb.newLabel());
        }

        int slot(int s) {
            return s >= firstShifted ? s + slotBase : s;
        }

        List<SwitchCase> cases(List<SwitchCase> in) {
            List<SwitchCase> out = new ArrayList<>();
            for (SwitchCase c : in) {
                out.add(SwitchCase.of(c.caseValue(), label(c.target())));
            }
            return out;
        }

        void emit(CodeElement e) {
            if (e instanceof LabelTarget lt) {
                cb.labelBinding(label(lt.label()));
            } else if (e instanceof BranchInstruction b) {
                cb.branch(b.opcode(), label(b.target()));
            } else if (e instanceof LookupSwitchInstruction s) {
                cb.lookupswitch(label(s.defaultTarget()), cases(s.cases()));
            } else if (e instanceof TableSwitchInstruction s) {
                cb.tableswitch(s.lowValue(), s.highValue(), label(s.defaultTarget()), cases(s.cases()));
            } else if (e instanceof ExceptionCatch ec) {
                if (ec.catchType().isPresent()) {
                    cb.exceptionCatch(label(ec.tryStart()), label(ec.tryEnd()), label(ec.handler()), map.cls(ec.catchType().get().asSymbol()));
                } else {
                    cb.exceptionCatchAll(label(ec.tryStart()), label(ec.tryEnd()), label(ec.handler()));
                }
            } else if (e instanceof LoadInstruction l) {
                cb.loadLocal(l.typeKind(), slot(l.slot()));
            } else if (e instanceof StoreInstruction s) {
                cb.storeLocal(s.typeKind(), slot(s.slot()));
            } else if (e instanceof IncrementInstruction i) {
                cb.iinc(slot(i.slot()), i.constant());
            } else if (e instanceof InvokeInstruction i) {
                invoke(i);
            } else if (e instanceof FieldInstruction f) {
                field(f);
            } else if (e instanceof NewObjectInstruction n) {
                cb.new_(map.cls(n.className().asSymbol()));
            } else if (e instanceof NewReferenceArrayInstruction n) {
                cb.anewarray(map.cls(n.componentType().asSymbol()));
            } else if (e instanceof NewMultiArrayInstruction n) {
                cb.multianewarray(map.cls(n.arrayType().asSymbol()), n.dimensions());
            } else if (e instanceof TypeCheckInstruction t) {
                cb.with(TypeCheckInstruction.of(t.opcode(), map.cls(t.type().asSymbol())));
            } else if (e instanceof ConstantInstruction.LoadConstantInstruction c) {
                ConstantDesc v = c.constantValue();
                ConstantDesc mapped = map.constant(v);
                if (mapped.equals(v)) {
                    cb.with(c);
                } else {
                    cb.ldc(mapped);
                }
            } else if (e instanceof InvokeDynamicInstruction d) {
                dynamic(d);
            } else if (e instanceof Instruction i) {
                cb.with(i);
            }
        }

        void invoke(InvokeInstruction i) {
            ClassDesc owner = i.owner().asSymbol();
            String name = i.name().stringValue();
            MethodTypeDesc type = i.typeSymbol();
            Opcode op = i.opcode();
            if (owner.equals(map.mixin)) {
                String key = MergeMap.methodKey(name, type);
                String newName = map.methods.getOrDefault(key, name);
                MethodTypeDesc newType = map.rawMethods.contains(key) ? type : map.type(type);
                if (op == Opcode.INVOKEINTERFACE && !map.targetInterface) {
                    op = Opcode.INVOKEVIRTUAL;
                } else if (op == Opcode.INVOKEVIRTUAL && map.targetInterface) {
                    op = Opcode.INVOKEINTERFACE;
                }
                cb.invoke(op, map.target, newName, newType, map.targetInterface);
                return;
            }
            boolean iface = i.isInterface();
            if (op == Opcode.INVOKESPECIAL && !iface && !name.equals("<init>") && owner.equals(map.mixinSuper) && map.targetSuper != null) {
                owner = map.targetSuper;
            }
            cb.invoke(op, map.cls(owner), name, map.type(type), iface);
        }

        void field(FieldInstruction f) {
            ClassDesc owner = f.owner().asSymbol();
            String name = f.name().stringValue();
            ClassDesc type = f.typeSymbol();
            if (owner.equals(map.mixin)) {
                cb.fieldAccess(f.opcode(), map.target, map.fields.getOrDefault(MergeMap.fieldKey(name, type), name), map.cls(type));
            } else {
                cb.fieldAccess(f.opcode(), map.cls(owner), name, map.cls(type));
            }
        }

        void dynamic(InvokeDynamicInstruction d) {
            DirectMethodHandleDesc bsm = map.handle(d.bootstrapMethod());
            List<ConstantDesc> args = d.bootstrapArgs();
            ConstantDesc[] mapped = new ConstantDesc[args.size()];
            boolean changed = !bsm.equals(d.bootstrapMethod());
            for (int i = 0; i < mapped.length; i++) {
                mapped[i] = map.constant(args.get(i));
                changed |= !mapped[i].equals(args.get(i));
            }
            MethodTypeDesc type = map.type(d.typeSymbol());
            changed |= !type.equals(d.typeSymbol());
            if (changed) {
                cb.invokedynamic(DynamicCallSiteDesc.of(bsm, d.name().stringValue(), type, mapped));
            } else {
                cb.with(d);
            }
        }
    }
}
