import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ModifyConstantKind implements InjectionKind {
    @Override
    public int phase() {
        return 14;
    }

    @Override
    public boolean handles(String annotationDescriptor) {
        return annotationDescriptor.equals(MixinSpec.MODIFY_CONSTANT);
    }

    record Spec(Object value, boolean isNull, Set<String> zeroConditions, int ordinal) {
    }

    static Spec spec(Annotation c) {
        List<String> conditions = new ArrayList<>();
        for (AnnotationValue v : MixinSpec.list(MixinSpec.element(c, "expandZeroConditions"))) {
            conditions.add(MixinSpec.enumName(v, ""));
        }
        Object value = null;
        if (MixinSpec.element(c, "intValue") != null) {
            value = MixinSpec.integer(MixinSpec.element(c, "intValue"), 0);
        } else if (MixinSpec.element(c, "floatValue") instanceof AnnotationValue.OfFloat f) {
            value = f.floatValue();
        } else if (MixinSpec.element(c, "longValue") instanceof AnnotationValue.OfLong l) {
            value = l.longValue();
        } else if (MixinSpec.element(c, "doubleValue") instanceof AnnotationValue.OfDouble d) {
            value = d.doubleValue();
        } else if (MixinSpec.element(c, "stringValue") != null) {
            value = MixinSpec.string(MixinSpec.element(c, "stringValue"), "");
        } else if (MixinSpec.element(c, "classValue") instanceof AnnotationValue.OfClass cl) {
            value = cl.classSymbol();
        }
        return new Spec(value, MixinSpec.bool(MixinSpec.element(c, "nullValue"), false), Set.copyOf(conditions),
                MixinSpec.integer(MixinSpec.element(c, "ordinal"), -1));
    }

    static List<Spec> specs(MixinSpec.Handler h) {
        List<Spec> out = new ArrayList<>();
        for (AnnotationValue v : MixinSpec.list(MixinSpec.element(h.raw(), "constant"))) {
            if (v instanceof AnnotationValue.OfAnnotation oa) {
                out.add(spec(oa.annotation()));
            }
        }
        return out;
    }

    static boolean same(Object a, ConstantDesc b) {
        if (a instanceof Integer x && b instanceof Integer y) {
            return x.intValue() == y.intValue();
        }
        return a != null && a.equals(b);
    }

    static boolean matches(Spec s, CodeElement e) {
        if (e instanceof ConstantInstruction ci) {
            ConstantDesc v = ci.constantValue();
            return (s.isNull() && v == ConstantDescs.NULL) || (s.value() != null && same(s.value(), v));
        }
        if (e instanceof TypeCheckInstruction t) {
            return t.opcode() == Opcode.INSTANCEOF && t.type().asSymbol().equals(s.value());
        }
        return e instanceof BranchInstruction bi && compareOpcode(bi.opcode()) != null && s.value() instanceof Integer n && n == 0
                && s.zeroConditions().stream().anyMatch(conditions(bi.opcode())::contains);
    }

    static ClassDesc typeOf(ConstantDesc v) {
        if (v instanceof Integer) {
            return ConstantDescs.CD_int;
        }
        if (v instanceof Long) {
            return ConstantDescs.CD_long;
        }
        if (v instanceof Float) {
            return ConstantDescs.CD_float;
        }
        if (v instanceof Double) {
            return ConstantDescs.CD_double;
        }
        if (v instanceof String) {
            return ConstantDescs.CD_String;
        }
        if (v instanceof ClassDesc) {
            return ConstantDescs.CD_Class;
        }
        return ConstantDescs.CD_Object;
    }

    static Opcode compareOpcode(Opcode zeroJump) {
        return switch (zeroJump) {
            case IFLT -> Opcode.IF_ICMPLT;
            case IFLE -> Opcode.IF_ICMPLE;
            case IFGE -> Opcode.IF_ICMPGE;
            case IFGT -> Opcode.IF_ICMPGT;
            default -> null;
        };
    }

    static Set<String> conditions(Opcode zeroJump) {
        return switch (zeroJump) {
            case IFLT, IFGE -> Set.of("LESS_THAN_ZERO", "GREATER_THAN_OR_EQUAL_TO_ZERO");
            case IFLE, IFGT -> Set.of("LESS_THAN_OR_EQUAL_TO_ZERO", "GREATER_THAN_ZERO");
            default -> Set.of();
        };
    }

    @Override
    public void addMembers(WeaveContext ctx, ClassBuilder cb, List<MixinSpec.Handler> handlers) {
        Counting.verify(ctx, handlers);
    }

    @Override
    public CodeTransform transform(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code, List<MixinSpec.Handler> handlers) {
        List<CodeElement> els = code.elementList();
        Map<Integer, List<MixinSpec.Handler>> sites = new HashMap<>();
        Sugar.Session session = Sugar.session(ctx, target, code);
        Map<Integer, List<Sugar.Plan>> plans = new HashMap<>();
        for (MixinSpec.Handler h : handlers) {
            List<Spec> specs = specs(h);
            ClassDesc handlerType = h.method().methodTypeSymbol().parameterType(0);
            int before = Counting.count(ctx, h);
            int[] r = CallSites.range(code, h.slices());
            int[] seen = new int[specs.size()];
            for (int i = r[0]; i < r[1]; i++) {
                CodeElement e = els.get(i);
                boolean hit = false;
                if (specs.isEmpty()) {
                    if (e instanceof ConstantInstruction ci) {
                        ConstantDesc v = ci.constantValue();
                        hit = typeOf(v).equals(handlerType) || (v instanceof Integer && isIntLike(handlerType));
                    }
                } else {
                    for (int n = 0; n < specs.size(); n++) {
                        Spec s = specs.get(n);
                        if (matches(s, e)) {
                            hit |= s.ordinal() < 0 || s.ordinal() == seen[n];
                            seen[n]++;
                        }
                    }
                }
                if (hit) {
                    sites.computeIfAbsent(i, k -> new ArrayList<>()).add(h);
                    plans.computeIfAbsent(i, k -> new ArrayList<>()).add(session.plan(h, h.method(), i));
                    Counting.add(ctx, h);
                }
            }
            if (Counting.count(ctx, h) == before) {
                ctx.log.println("  modifyconstant " + h.method().methodName().stringValue() + ": no constant matched in " + target.name());
            }
        }
        if (sites.isEmpty()) {
            return null;
        }
        int[] counter = {0};
        return InsnOps.wrap(session, (cb, ce) -> {
            int i = counter[0]++;
            List<MixinSpec.Handler> hs = sites.get(i);
            if (hs == null) {
                cb.with(ce);
                return;
            }
            if (ce instanceof ConstantInstruction ci) {
                cb.with(ce);
                ClassDesc type = typeOf(ci.constantValue());
                for (int k = 0; k < hs.size(); k++) {
                    InsnOps.invokeHandler(cb, hs.get(k), target, List.of(type), plans.get(i).get(k));
                }
            } else if (ce instanceof BranchInstruction bi) {
                cb.iconst_0();
                for (int k = 0; k < hs.size(); k++) {
                    InsnOps.invokeHandler(cb, hs.get(k), target, List.of(ConstantDescs.CD_int), plans.get(i).get(k));
                }
                cb.branch(compareOpcode(bi.opcode()), bi.target());
            } else if (ce instanceof TypeCheckInstruction t) {
                cb.ldc(t.type().asSymbol());
                for (int k = 0; k < hs.size(); k++) {
                    InsnOps.invokeHandler(cb, hs.get(k), target, List.of(ConstantDescs.CD_Object, ConstantDescs.CD_Class), plans.get(i).get(k));
                }
            } else {
                cb.with(ce);
            }
        });
    }

    static boolean isIntLike(ClassDesc t) {
        return Set.of("I", "S", "B", "C", "Z").contains(t.descriptorString());
    }
}
