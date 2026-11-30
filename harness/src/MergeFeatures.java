import java.lang.classfile.AccessFlags;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassElement;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Interfaces;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;

final class MergeFeatures {
    private MergeFeatures() {
    }

    static ClassTransform merge(WeaveContext ctx) {
        MergePlan plan = MergePlan.build(ctx);
        ClassTransform each = (cb, ce) -> element(plan, cb, ce);
        return each.andThen(ClassTransform.endHandler(cb -> additions(plan, cb)));
    }

    private static void element(MergePlan plan, ClassBuilder cb, ClassElement ce) {
        if (ce instanceof Interfaces) {
            return;
        }
        if (ce instanceof java.lang.classfile.attribute.NestMembersAttribute n) {
            plan.nestMembers = n;
        } else if (ce instanceof MethodModel m) {
            method(plan, cb, m);
        } else if (ce instanceof FieldModel f) {
            if (plan.mutableFields.contains(MergeMap.fieldKey(f.fieldName().stringValue(), f.fieldTypeSymbol()))) {
                cb.transformField(f, (fb, fe) -> {
                    if (fe instanceof AccessFlags af) {
                        fb.withFlags(af.flagsMask() & ~MergePlan.FINAL);
                    } else {
                        fb.with(fe);
                    }
                });
            } else {
                cb.with(f);
            }
        } else {
            cb.with(ce);
        }
    }

    private static void method(MergePlan plan, ClassBuilder cb, MethodModel m) {
        String name = m.methodName().stringValue();
        String key = name + m.methodType().stringValue();
        String displaced = plan.displaced.get(key);
        if (displaced != null) {
            MethodTransform keepBody = (b, e) -> {
                if (!(e instanceof AccessFlags)) {
                    b.with(e);
                }
            };
            cb.withMethod(displaced, m.methodTypeSymbol(), m.flags().flagsMask(), mb -> mb.transform(m, keepBody));
        }
        MergePlan.Replace r = plan.replaced.get(key);
        if (r != null) {
            cb.withMethod(name, m.methodTypeSymbol(), r.flags(), mb -> {
                MergeCode.copyMethodAttributes(r.source(), mb);
                mb.withCode(c -> MergeCode.copy(r.source().code().get(), c, r.unit().map));
            });
        } else if (name.equals("<init>") && m.code().isPresent() && !plan.ctorInits.isEmpty()) {
            cb.transformMethod(m, MethodTransform.transformingCode(constructorTransform(plan, (CodeAttribute) m.code().get())));
        } else if (name.equals("<clinit>") && m.code().isPresent() && !plan.clinits.isEmpty()) {
            cb.transformMethod(m, MethodTransform.transformingCode(staticTransform(plan, (CodeAttribute) m.code().get())));
        } else {
            cb.with(m);
        }
    }

    private static CodeTransform constructorTransform(MergePlan plan, CodeAttribute code) {
        int base = code.maxLocals();
        int[] depth = {0};
        boolean[] done = {false};
        return (cb, ce) -> {
            cb.with(ce);
            if (done[0]) {
                return;
            }
            if (ce instanceof NewObjectInstruction) {
                depth[0]++;
            } else if (ce instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")) {
                if (depth[0] > 0) {
                    depth[0]--;
                } else {
                    done[0] = true;
                    if (!inv.owner().asSymbol().equals(plan.targetDesc)) {
                        for (MergePlan.Unit u : plan.ctorInits) {
                            MergeCode.inline(u.ctor.code().get(), cb, u.map, true, base);
                        }
                    }
                }
            }
        };
    }

    private static CodeTransform staticTransform(MergePlan plan, CodeAttribute code) {
        int base = code.maxLocals();
        int last = MergeCode.lastReturn(code.elementList());
        int[] index = {0};
        return (cb, ce) -> {
            if (index[0]++ == last) {
                for (MergePlan.Unit u : plan.clinits) {
                    MergeCode.inline(u.clinit.code().get(), cb, u.map, false, base);
                }
            }
            cb.with(ce);
        };
    }

    private static void additions(MergePlan plan, ClassBuilder cb) {
        List<ClassDesc> ifaces = new ArrayList<>();
        for (ClassEntry e : plan.target.interfaces()) {
            ifaces.add(e.asSymbol());
        }
        for (ClassDesc d : plan.interfaces) {
            if (!ifaces.contains(d) && !d.equals(plan.targetDesc)) {
                ifaces.add(d);
            }
        }
        if (!ifaces.isEmpty()) {
            cb.withInterfaceSymbols(ifaces);
        }
        for (MergePlan.FieldAdd f : plan.fieldAdds) {
            cb.withField(f.name(), f.type(), fb -> {
                fb.withFlags(f.flags());
                MergeCode.copyFieldAttributes(f.source(), fb);
            });
        }
        for (MergePlan.MethodAdd a : plan.methodAdds.values()) {
            cb.withMethod(a.name(), a.type(), a.flags(), mb -> {
                MergeCode.copyMethodAttributes(a.source(), mb);
                if (a.body() != null) {
                    mb.withCode(a.body());
                } else if (a.source().code().isPresent()) {
                    mb.withCode(c -> MergeCode.copy(a.source().code().get(), c, a.unit().map));
                }
            });
        }
        boolean hasClinit = false;
        for (MethodModel m : plan.target.methods()) {
            hasClinit |= m.methodName().equalsString("<clinit>");
        }
        if (!hasClinit && !plan.clinits.isEmpty()) {
            cb.withMethodBody("<clinit>", MethodTypeDesc.of(ConstantDescs.CD_void), MergePlan.STATIC, c -> {
                for (MergePlan.Unit u : plan.clinits) {
                    MergeCode.inline(u.clinit.code().get(), c, u.map, false, 0);
                }
                c.return_();
            });
        }
        MergeInner.finish(plan, cb);
    }
}
