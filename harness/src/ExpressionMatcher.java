import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.ArrayLoadInstruction;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ConvertInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.NewPrimitiveArrayInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

final class ExpressionMatcher {
    private ExpressionMatcher() {
    }

    static final String VALUE = "MIXINEXTRAS:EXPRESSION";
    static final String EXPRESSION = "Lcom/llamalad7/mixinextras/expression/Expression;";
    static final String DEFINITION = "Lcom/llamalad7/mixinextras/expression/Definition;";
    static final String DEFINITIONS = "Lcom/llamalad7/mixinextras/expression/Definitions;";

    record Local(int ordinal, int index, String name, ClassDesc type, boolean argsOnly) {
    }

    static final class Defs {
        final List<String> methods = new ArrayList<>();
        final List<String> fields = new ArrayList<>();
        final List<ClassDesc> types = new ArrayList<>();
        final List<Local> locals = new ArrayList<>();
    }

    static List<Integer> find(CodeModel code, MixinSpec.Handler h, MixinSpec.At at) {
        List<String> sources = new ArrayList<>();
        for (Annotation a : MixinSpec.annotations(h.method())) {
            if (a.className().equalsString(EXPRESSION)) {
                sources.addAll(MixinSpec.strings(MixinSpec.element(a, "value")));
            }
        }
        if (sources.isEmpty()) {
            throw error(h, "an @At of " + VALUE + " needs an @Expression on the handler");
        }
        Map<String, Defs> defs = definitions(h);
        List<ExpressionParser.Node> roots = new ArrayList<>();
        for (String s : sources) {
            try {
                ExpressionParser.Node root = ExpressionParser.parse(s);
                validate(root, defs);
                roots.add(root);
            } catch (MixinSpec.MixinError e) {
                throw error(h, e.getMessage());
            }
        }
        List<CodeElement> els = code.elementList();
        ExpressionFlow flow = ExpressionFlow.build(els);
        boolean isStatic = code.parent().map(m -> m.flags().has(AccessFlag.STATIC)).orElse(false);
        Locals locals = Locals.of(code, els, isStatic);
        int[] range = CallSites.range(code, h.slices());
        TreeSet<Integer> hits = new TreeSet<>();
        for (ExpressionFlow.Node n : flow.nodes) {
            for (ExpressionParser.Node root : roots) {
                Matcher m = new Matcher(defs, isStatic, locals);
                if (m.match(root, n)) {
                    ExpressionFlow.Node site = m.captured != null ? m.captured : n;
                    if (!site.synthetic() && site.index >= range[0] && site.index < range[1]) {
                        hits.add(site.index);
                    }
                }
            }
        }
        List<Integer> out = new ArrayList<>(hits);
        if (at.ordinal() >= 0) {
            return at.ordinal() < out.size() ? List.of(out.get(at.ordinal())) : List.of();
        }
        return out;
    }

    static String jumpCondition(Opcode op) {
        String name = op.name();
        if (name.equals("IFNULL")) {
            return "EQ";
        }
        if (name.equals("IFNONNULL")) {
            return "NE";
        }
        return name.substring(name.length() - 2);
    }

    static boolean negatesJump(CodeModel code, MixinSpec.Handler h, MixinSpec.At at, int index) {
        if (!at.value().equals(VALUE) || !(code.elementList().get(index) instanceof BranchInstruction br)) {
            return false;
        }
        List<ExpressionParser.Node> roots = new ArrayList<>();
        for (Annotation a : MixinSpec.annotations(h.method())) {
            if (a.className().equalsString(EXPRESSION)) {
                MixinSpec.strings(MixinSpec.element(a, "value")).forEach(src -> roots.add(ExpressionParser.parse(src)));
            }
        }
        List<CodeElement> els = code.elementList();
        ExpressionFlow flow = ExpressionFlow.build(els);
        boolean isStatic = code.parent().map(m -> m.flags().has(AccessFlag.STATIC)).orElse(false);
        Locals locals = Locals.of(code, els, isStatic);
        Map<String, Defs> defs = definitions(h);
        for (ExpressionFlow.Node n : flow.nodes) {
            for (ExpressionParser.Node root : roots) {
                Matcher m = new Matcher(defs, isStatic, locals);
                if (m.match(root, n) && (m.captured != null ? m.captured : n).index == index && m.comparedOp != null) {
                    String wanted = switch (m.comparedOp) {
                        case "==" -> "EQ";
                        case "!=" -> "NE";
                        case "<" -> "LT";
                        case ">=" -> "GE";
                        case ">" -> "GT";
                        default -> "LE";
                    };
                    return !wanted.equals(jumpCondition(br.opcode()));
                }
            }
        }
        return false;
    }

    private static MixinSpec.MixinError error(MixinSpec.Handler h, String message) {
        return new MixinSpec.MixinError("[" + h.mixin().modId + "] " + h.mixin().simpleName() + "#" + h.method().methodName().stringValue()
                + ": " + message);
    }

    static Map<String, Defs> definitions(MixinSpec.Handler h) {
        Map<String, Defs> out = new HashMap<>();
        List<Annotation> all = new ArrayList<>(MixinSpec.annotations(h.mixin().model));
        all.addAll(MixinSpec.annotations(h.method()));
        for (Annotation a : all) {
            if (a.className().equalsString(DEFINITION)) {
                define(out, a);
            } else if (a.className().equalsString(DEFINITIONS)) {
                for (AnnotationValue v : MixinSpec.list(MixinSpec.element(a, "value"))) {
                    if (v instanceof AnnotationValue.OfAnnotation oa) {
                        define(out, oa.annotation());
                    }
                }
            }
        }
        return out;
    }

    private static String firstName(List<String> names) {
        return names.isEmpty() ? "" : names.get(0);
    }

    private static void define(Map<String, Defs> out, Annotation a) {
        Defs d = out.computeIfAbsent(MixinSpec.string(MixinSpec.element(a, "id"), ""), k -> new Defs());
        d.methods.addAll(MixinSpec.strings(MixinSpec.element(a, "method")));
        d.fields.addAll(MixinSpec.strings(MixinSpec.element(a, "field")));
        for (AnnotationValue v : MixinSpec.list(MixinSpec.element(a, "type"))) {
            if (v instanceof AnnotationValue.OfClass c) {
                d.types.add(c.classSymbol());
            }
        }
        for (AnnotationValue v : MixinSpec.list(MixinSpec.element(a, "local"))) {
            if (v instanceof AnnotationValue.OfAnnotation oa) {
                Annotation l = oa.annotation();
                AnnotationValue type = MixinSpec.element(l, "type");
                d.locals.add(new Local(MixinSpec.integer(MixinSpec.element(l, "ordinal"), -1), MixinSpec.integer(MixinSpec.element(l, "index"), -1),
                        firstName(MixinSpec.strings(MixinSpec.element(l, "name"))), type instanceof AnnotationValue.OfClass c ? c.classSymbol() : null,
                        MixinSpec.bool(MixinSpec.element(l, "argsOnly"), false)));
            }
        }
    }

    private static void validate(ExpressionParser.Node n, Map<String, Defs> defs) {
        switch (n) {
            case ExpressionParser.Capture c -> validate(c.inner(), defs);
            case ExpressionParser.Ident i -> need(defs, i.id(), "name");
            case ExpressionParser.Call c -> {
                if (!c.id().equals(ExpressionParser.ANY)) {
                    need(defs, c.id(), "method");
                }
                if (c.receiver() != null) {
                    validateReceiver(c.receiver(), defs);
                }
                c.args().forEach(a -> validate(a, defs));
            }
            case ExpressionParser.Member m -> {
                if (!(m.id().equals("length") && !defs.containsKey("length")) && !m.id().equals(ExpressionParser.ANY)) {
                    need(defs, m.id(), "field");
                }
                validateReceiver(m.receiver(), defs);
            }
            case ExpressionParser.Binary b -> {
                validate(b.left(), defs);
                validate(b.right(), defs);
            }
            case ExpressionParser.Unary u -> validate(u.operand(), defs);
            case ExpressionParser.InstanceOf i -> {
                needType(defs, i.type());
                validate(i.operand(), defs);
            }
            case ExpressionParser.New x -> {
                needType(defs, x.type());
                x.args().forEach(a -> validate(a, defs));
            }
            case ExpressionParser.NewArray x -> {
                needType(defs, x.type());
                validate(x.size(), defs);
            }
            case ExpressionParser.Cast c -> {
                needType(defs, c.type());
                validate(c.operand(), defs);
            }
            case ExpressionParser.Index i -> {
                validate(i.array(), defs);
                validate(i.index(), defs);
            }
            case ExpressionParser.Assign a -> {
                validate(a.target(), defs);
                validate(a.value(), defs);
            }
            case ExpressionParser.ClassLit c -> needType(defs, c.type());
            case ExpressionParser.MethodRef r -> {
                need(defs, r.id(), "method");
                if (r.receiver() != null) {
                    validateReceiver(r.receiver(), defs);
                }
            }
            default -> {
            }
        }
    }

    private static void validateReceiver(ExpressionParser.Node r, Map<String, Defs> defs) {
        if (r instanceof ExpressionParser.Ident i && defs.containsKey(i.id()) && !defs.get(i.id()).types.isEmpty()
                && defs.get(i.id()).locals.isEmpty() && defs.get(i.id()).fields.isEmpty()) {
            return;
        }
        validate(r, defs);
    }

    private static void need(Map<String, Defs> defs, String id, String what) {
        if (!defs.containsKey(id)) {
            throw new MixinSpec.MixinError("no @Definition with id '" + id + "' for the " + what + " used in the expression");
        }
    }

    private static void needType(Map<String, Defs> defs, String id) {
        if (!id.equals(ExpressionParser.ANY) && !ExpressionParser.PRIMITIVES.contains(id) && (!defs.containsKey(id) || defs.get(id).types.isEmpty())) {
            throw new MixinSpec.MixinError("no @Definition with a type for '" + id + "' used in the expression");
        }
    }

    static final class Locals {
        final Map<Integer, TypeKind> kinds = new TreeMap<>();
        final Map<Integer, java.util.Set<String>> names = new HashMap<>();
        int paramSlots;

        static Locals of(CodeModel code, List<CodeElement> els, boolean isStatic) {
            Locals l = new Locals();
            code.parent().ifPresent(m -> {
                int slot = isStatic ? 0 : 1;
                for (ClassDesc p : m.methodTypeSymbol().parameterList()) {
                    l.kinds.put(slot, TypeKind.from(p));
                    slot += TypeKind.from(p).slotSize();
                }
                l.paramSlots = slot;
            });
            for (CodeElement e : els) {
                if (e instanceof LoadInstruction li) {
                    l.kinds.putIfAbsent(li.slot(), li.typeKind());
                } else if (e instanceof StoreInstruction si) {
                    l.kinds.putIfAbsent(si.slot(), si.typeKind());
                }
            }
            code.findAttribute(Attributes.localVariableTable()).ifPresent(t -> t.localVariables().forEach(v -> l.names.computeIfAbsent(v.slot(), k -> new java.util.HashSet<>()).add(v.name().stringValue())));
            return l;
        }

        boolean matches(Local def, int slot, TypeKind kind, boolean isStatic) {
            if (!isStatic && slot == 0) {
                return false;
            }
            if (def.index() >= 0) {
                return def.index() == slot;
            }
            if (def.argsOnly() && slot >= paramSlots) {
                return false;
            }
            if (!def.name().isEmpty()) {
                return names.getOrDefault(slot, java.util.Set.of()).contains(def.name());
            }
            TypeKind wanted = def.type() != null ? TypeKind.from(def.type()) : kind;
            if (wanted != kind) {
                return false;
            }
            if (def.ordinal() < 0) {
                return true;
            }
            int n = 0;
            for (Map.Entry<Integer, TypeKind> e : kinds.entrySet()) {
                if ((isStatic || e.getKey() != 0) && e.getValue() == wanted) {
                    if (e.getKey() == slot) {
                        return n == def.ordinal();
                    }
                    n++;
                }
            }
            return false;
        }
    }

    static final Map<String, String> ARITHMETIC = Map.ofEntries(Map.entry("+", "ADD"), Map.entry("-", "SUB"), Map.entry("*", "MUL"),
            Map.entry("/", "DIV"), Map.entry("%", "REM"), Map.entry("<<", "SHL"), Map.entry(">>", "SHR"), Map.entry(">>>", "USHR"),
            Map.entry("&", "AND"), Map.entry("|", "OR"), Map.entry("^", "XOR"));

    static final Map<String, Set<String>> COMPARISONS = Map.of("==", Set.of("EQ", "NE"), "!=", Set.of("EQ", "NE"), "<", Set.of("LT", "GE"),
            ">=", Set.of("LT", "GE"), ">", Set.of("GT", "LE"), "<=", Set.of("GT", "LE"));

    static final ClassDesc LAMBDA_FACTORY = ClassDesc.of("java.lang.invoke.LambdaMetafactory");

    static final class Matcher {
        final Map<String, Defs> defs;
        final boolean isStatic;
        final Locals locals;
        ExpressionFlow.Node captured;
        String comparedOp;

        Matcher(Map<String, Defs> defs, boolean isStatic, Locals locals) {
            this.defs = defs;
            this.isStatic = isStatic;
            this.locals = locals;
        }

        boolean match(ExpressionParser.Node ast, ExpressionFlow.Node n) {
            if (n.synthetic()) {
                return ast instanceof ExpressionParser.Wild;
            }
            return switch (ast) {
                case ExpressionParser.Wild w -> true;
                case ExpressionParser.Capture c -> match(c.inner(), n) && capture(n);
                case ExpressionParser.Lit l -> n.insn instanceof ConstantInstruction ci && sameLiteral(l.value(), ci.constantValue());
                case ExpressionParser.This t -> n.insn instanceof LoadInstruction l && l.typeKind() == TypeKind.REFERENCE && l.slot() == 0 && !isStatic;
                case ExpressionParser.Ident i -> identifier(i, n);
                case ExpressionParser.Call c -> call(c, n);
                case ExpressionParser.Member m -> member(m, n);
                case ExpressionParser.Binary b -> binary(b, n);
                case ExpressionParser.Unary u -> unary(u, n);
                case ExpressionParser.InstanceOf i -> n.insn instanceof TypeCheckInstruction t && t.opcode() == Opcode.INSTANCEOF
                        && typeIs(i.type(), t.type().asSymbol()) && match(i.operand(), n.in.get(0));
                case ExpressionParser.New x -> n.insn instanceof NewObjectInstruction o && n.ctor != null && typeIs(x.type(), o.className().asSymbol())
                        && args(x.args(), 0, n.in, 0);
                case ExpressionParser.NewArray x -> newArray(x, n);
                case ExpressionParser.Cast c -> cast(c, n);
                case ExpressionParser.Index i -> n.insn instanceof ArrayLoadInstruction && match(i.array(), n.in.get(0)) && match(i.index(), n.in.get(1));
                case ExpressionParser.Assign a -> assign(a, n);
                case ExpressionParser.ClassLit c -> n.insn instanceof ConstantInstruction ci && ci.constantValue() instanceof ClassDesc d
                        && typeIs(c.type(), d);
                case ExpressionParser.MethodRef r -> methodRef(r, n);
                case ExpressionParser.Ellipsis e -> false;
            };
        }

        private boolean capture(ExpressionFlow.Node n) {
            captured = n;
            return true;
        }

        private boolean typeIs(String id, ClassDesc actual) {
            if (id.equals(ExpressionParser.ANY)) {
                return true;
            }
            if (ExpressionParser.PRIMITIVES.contains(id)) {
                return actual.isPrimitive() && actual.displayName().equals(id);
            }
            Defs d = defs.get(id);
            return d != null && d.types.contains(actual);
        }

        private static boolean sameLiteral(Object want, Object have) {
            if (want == null) {
                return have == ConstantDescs.NULL;
            }
            if ((want instanceof Double || want instanceof Float) && (have instanceof Double || have instanceof Float)) {
                return String.valueOf(((Number) want).doubleValue()).equals(have.toString());
            }
            return want.equals(have);
        }

        private boolean identifier(ExpressionParser.Ident i, ExpressionFlow.Node n) {
            Defs d = defs.get(i.id());
            if (d == null) {
                return false;
            }
            if (n.insn instanceof LoadInstruction l) {
                for (Local def : d.locals) {
                    if (locals.matches(def, l.slot(), l.typeKind(), isStatic)) {
                        return true;
                    }
                }
                return false;
            }
            return n.insn instanceof FieldInstruction f && f.opcode() == Opcode.GETSTATIC && fieldIs(d, f);
        }

        private boolean fieldIs(Defs d, FieldInstruction f) {
            for (String s : d.fields) {
                if (CallSites.matchesField(f, CallSites.parse(s))) {
                    return true;
                }
            }
            return false;
        }

        private boolean staticOwner(ExpressionParser.Node receiver, ClassDesc owner) {
            if (receiver == null) {
                return true;
            }
            if (receiver instanceof ExpressionParser.Ident i) {
                Defs d = defs.get(i.id());
                return d != null && d.types.contains(owner);
            }
            return false;
        }

        private boolean call(ExpressionParser.Call c, ExpressionFlow.Node n) {
            if (!(n.insn instanceof InvokeInstruction inv) || inv.name().equalsString("<init>")) {
                return false;
            }
            Defs d = defs.get(c.id());
            boolean named = c.id().equals(ExpressionParser.ANY);
            for (String s : d == null ? List.<String>of() : d.methods) {
                named |= CallSites.matchesInvoke(inv, CallSites.parse(s));
            }
            if (!named) {
                return false;
            }
            if (inv.opcode() == Opcode.INVOKESTATIC) {
                return staticOwner(c.receiver(), inv.owner().asSymbol()) && args(c.args(), 0, n.in, 0);
            }
            return c.receiver() != null && !(c.receiver() instanceof ExpressionParser.Ident i && isTypeOnly(i.id())) && match(c.receiver(), n.in.get(0))
                    && args(c.args(), 0, n.in, 1);
        }

        private boolean methodRef(ExpressionParser.MethodRef r, ExpressionFlow.Node n) {
            if (!(n.insn instanceof InvokeDynamicInstruction d) || !d.bootstrapMethod().owner().equals(LAMBDA_FACTORY)) {
                return false;
            }
            Defs defined = defs.get(r.id());
            if (defined == null || d.bootstrapArgs().size() < 2 || !(d.bootstrapArgs().get(1) instanceof DirectMethodHandleDesc impl)) {
                return false;
            }
            boolean named = false;
            for (String s : defined.methods) {
                CallSites.Selector spec = CallSites.parse(s);
                named |= impl.methodName().equals(spec.name()) && (spec.owner() == null || spec.owner().equals(impl.owner().descriptorString().replaceAll("^L|;$", "")))
                        && (spec.desc() == null || spec.desc().equals(impl.lookupDescriptor()));
            }
            if (!named) {
                return false;
            }
            if (r.receiver() == null) {
                return n.in.isEmpty();
            }
            return n.in.size() == 1 && match(r.receiver(), n.in.get(0));
        }

        private boolean isTypeOnly(String id) {
            Defs d = defs.get(id);
            return d != null && !d.types.isEmpty() && d.fields.isEmpty() && d.locals.isEmpty();
        }

        private boolean args(List<ExpressionParser.Node> want, int w, List<ExpressionFlow.Node> have, int h) {
            if (w == want.size()) {
                return h == have.size();
            }
            if (want.get(w) instanceof ExpressionParser.Ellipsis) {
                for (int skip = h; skip <= have.size(); skip++) {
                    if (args(want, w + 1, have, skip)) {
                        return true;
                    }
                }
                return false;
            }
            return h < have.size() && match(want.get(w), have.get(h)) && args(want, w + 1, have, h + 1);
        }

        private boolean member(ExpressionParser.Member m, ExpressionFlow.Node n) {
            Defs d = defs.get(m.id());
            boolean any = m.id().equals(ExpressionParser.ANY);
            if (n.insn instanceof OperatorInstruction op && op.opcode() == Opcode.ARRAYLENGTH) {
                return (any || m.id().equals("length") && d == null) && match(m.receiver(), n.in.get(0));
            }
            if (!(n.insn instanceof FieldInstruction f) || !any && (d == null || !fieldIs(d, f))) {
                return false;
            }
            if (f.opcode() == Opcode.GETSTATIC) {
                return staticOwner(m.receiver(), f.owner().asSymbol());
            }
            return f.opcode() == Opcode.GETFIELD && match(m.receiver(), n.in.get(0));
        }

        private boolean binary(ExpressionParser.Binary b, ExpressionFlow.Node n) {
            String base = ARITHMETIC.get(b.op());
            if (base != null) {
                if (!(n.insn instanceof OperatorInstruction op)) {
                    return false;
                }
                String name = op.opcode().name();
                return name.length() == base.length() + 1 && name.endsWith(base) && match(b.left(), n.in.get(0)) && match(b.right(), n.in.get(1));
            }
            Set<String> conditions = COMPARISONS.get(b.op());
            if (conditions == null || !(n.insn instanceof BranchInstruction br)) {
                return false;
            }
            if (!comparison(b, br, conditions, n)) {
                return false;
            }
            comparedOp = b.op();
            return true;
        }

        private boolean comparison(ExpressionParser.Binary b, BranchInstruction br, Set<String> conditions, ExpressionFlow.Node n) {
            String name = br.opcode().name();
            if (name.startsWith("IF_")) {
                return conditions.contains(name.substring(name.length() - 2)) && match(b.left(), n.in.get(0)) && match(b.right(), n.in.get(1));
            }
            if (name.equals("IFNULL") || name.equals("IFNONNULL")) {
                return conditions.contains(name.equals("IFNULL") ? "EQ" : "NE") && match(b.left(), n.in.get(0)) && implicit(b.right(), null);
            }
            if (!name.startsWith("IF") || name.equals("GOTO") || !conditions.contains(name.substring(2))) {
                return false;
            }
            ExpressionFlow.Node operand = n.in.get(0);
            if (operand.insn instanceof OperatorInstruction cmp && cmp.opcode().name().endsWith("CMP")
                    || operand.insn instanceof OperatorInstruction c2 && (c2.opcode().name().startsWith("FCMP") || c2.opcode().name().startsWith("DCMP"))) {
                return match(b.left(), operand.in.get(0)) && match(b.right(), operand.in.get(1));
            }
            return match(b.left(), operand) && implicit(b.right(), 0);
        }

        private boolean implicit(ExpressionParser.Node ast, Object value) {
            return switch (ast) {
                case ExpressionParser.Wild w -> true;
                case ExpressionParser.Lit l -> java.util.Objects.equals(l.value(), value);
                case ExpressionParser.Capture c -> implicit(c.inner(), value);
                default -> false;
            };
        }

        private boolean unary(ExpressionParser.Unary u, ExpressionFlow.Node n) {
            if (!(n.insn instanceof OperatorInstruction op)) {
                return false;
            }
            String name = op.opcode().name();
            if (u.op().equals("-")) {
                return name.endsWith("NEG") && match(u.operand(), n.in.get(0));
            }
            return (name.equals("IXOR") || name.equals("LXOR")) && n.in.get(1).insn instanceof ConstantInstruction ci
                    && (ci.constantValue().equals(-1) || ci.constantValue().equals(-1L)) && match(u.operand(), n.in.get(0));
        }

        private boolean newArray(ExpressionParser.NewArray x, ExpressionFlow.Node n) {
            if (n.insn instanceof NewPrimitiveArrayInstruction p) {
                return p.typeKind().name().equalsIgnoreCase(x.type()) && match(x.size(), n.in.get(0));
            }
            return n.insn instanceof NewReferenceArrayInstruction r && typeIs(x.type(), r.componentType().asSymbol()) && match(x.size(), n.in.get(0));
        }

        private boolean cast(ExpressionParser.Cast c, ExpressionFlow.Node n) {
            if (ExpressionParser.PRIMITIVES.contains(c.type())) {
                return n.insn instanceof ConvertInstruction cv && cv.toType().name().equalsIgnoreCase(c.type()) && match(c.operand(), n.in.get(0));
            }
            if (c.type().equals(ExpressionParser.ANY) && n.insn instanceof ConvertInstruction) {
                return match(c.operand(), n.in.get(0));
            }
            return n.insn instanceof TypeCheckInstruction t && t.opcode() == Opcode.CHECKCAST && typeIs(c.type(), t.type().asSymbol())
                    && match(c.operand(), n.in.get(0));
        }

        private boolean assign(ExpressionParser.Assign a, ExpressionFlow.Node n) {
            ExpressionParser.Node target = a.target();
            if (target instanceof ExpressionParser.Index i) {
                return n.insn instanceof ArrayStoreInstruction && match(i.array(), n.in.get(0)) && match(i.index(), n.in.get(1))
                        && match(a.value(), n.in.get(2));
            }
            if (target instanceof ExpressionParser.Wild) {
                if (n.insn instanceof ArrayStoreInstruction) {
                    return match(a.value(), n.in.get(2));
                }
                if (n.insn instanceof StoreInstruction) {
                    return match(a.value(), n.in.get(0));
                }
                return n.insn instanceof FieldInstruction f && f.opcode() == Opcode.PUTSTATIC && match(a.value(), n.in.get(0))
                        || n.insn instanceof FieldInstruction g && g.opcode() == Opcode.PUTFIELD && match(a.value(), n.in.get(1));
            }
            if (target instanceof ExpressionParser.Ident i) {
                Defs d = defs.get(i.id());
                if (d == null) {
                    return false;
                }
                if (n.insn instanceof StoreInstruction s) {
                    for (Local def : d.locals) {
                        if (locals.matches(def, s.slot(), s.typeKind(), isStatic)) {
                            return match(a.value(), n.in.get(0));
                        }
                    }
                    return false;
                }
                return n.insn instanceof FieldInstruction f && f.opcode() == Opcode.PUTSTATIC && fieldIs(d, f) && match(a.value(), n.in.get(0));
            }
            if (target instanceof ExpressionParser.Member m) {
                Defs d = defs.get(m.id());
                boolean any = m.id().equals(ExpressionParser.ANY);
                if (!(n.insn instanceof FieldInstruction f) || !any && (d == null || !fieldIs(d, f))) {
                    return false;
                }
                if (f.opcode() == Opcode.PUTSTATIC) {
                    return staticOwner(m.receiver(), f.owner().asSymbol()) && match(a.value(), n.in.get(0));
                }
                return f.opcode() == Opcode.PUTFIELD && match(m.receiver(), n.in.get(0)) && match(a.value(), n.in.get(1));
            }
            return false;
        }
    }
}
