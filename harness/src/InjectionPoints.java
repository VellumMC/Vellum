import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.classfile.instruction.ThrowInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

final class InjectionPoints {
    private InjectionPoints() {
    }

    interface Filter {
        boolean accept(int elementIndex, Instruction insn);
    }

    record Member(String owner, String name, String desc) {
        static Member parse(String text, boolean field) {
            String s = text.trim();
            int semi = s.indexOf(';');
            int paren = s.indexOf('(');
            int colon = s.indexOf(':');
            int boundary = field ? (colon >= 0 ? colon : -1) : (paren >= 0 ? paren : -1);
            String owner = null;
            if (s.startsWith("L") && semi > 0 && (boundary < 0 || semi < boundary)) {
                owner = s.substring(1, semi);
                s = s.substring(semi + 1);
            } else {
                int split = boundary >= 0 ? s.lastIndexOf('.', boundary) : s.lastIndexOf('.');
                if (split > 0) {
                    owner = s.substring(0, split);
                    s = s.substring(split + 1);
                }
            }
            if (owner != null) {
                owner = owner.replace('.', '/');
            }
            String name;
            String desc = null;
            if (field) {
                int c = s.indexOf(':');
                name = c >= 0 ? s.substring(0, c) : s;
                desc = c >= 0 ? s.substring(c + 1) : null;
            } else {
                int p = s.indexOf('(');
                name = p >= 0 ? s.substring(0, p) : s;
                desc = p >= 0 ? s.substring(p) : null;
            }
            return new Member(owner, name.isEmpty() ? null : name, desc == null || desc.isEmpty() ? null : desc);
        }

        boolean matches(String actualOwner, String actualName, String actualDesc) {
            if (owner != null && !owner.equals(actualOwner)) {
                return false;
            }
            if (name != null && !name.equals(actualName)) {
                return false;
            }
            if (desc == null) {
                return true;
            }
            if (desc.endsWith(")")) {
                return actualDesc.startsWith(desc);
            }
            return desc.equals(actualDesc);
        }
    }

    record NewTarget(String cls, String ctor) {
        static NewTarget parse(String text) {
            String wanted = null;
            String ctorDesc = null;
            String t = text.trim();
            if (!t.isEmpty()) {
                if (t.startsWith("(")) {
                    int close = t.indexOf(')');
                    ctorDesc = t.substring(0, close + 1);
                    wanted = t.substring(close + 1);
                } else if (t.contains("<init>")) {
                    int at2 = t.indexOf("<init>");
                    wanted = t.substring(0, at2);
                    ctorDesc = t.substring(at2 + 6);
                    int close = ctorDesc.indexOf(')');
                    if (close >= 0) {
                        ctorDesc = ctorDesc.substring(0, close + 1);
                    }
                } else {
                    wanted = t;
                }
                if (wanted != null && wanted.startsWith("L") && wanted.endsWith(";")) {
                    wanted = wanted.substring(1, wanted.length() - 1);
                }
                if (wanted != null) {
                    wanted = wanted.replace('.', '/');
                }
            }
            return new NewTarget(wanted == null || wanted.isEmpty() ? null : wanted, ctorDesc == null || ctorDesc.isEmpty() ? null : ctorDesc);
        }

        boolean matches(String className, String ctorType) {
            return (cls == null || cls.equals(className)) && (ctor == null || ctorType.startsWith(ctor));
        }
    }

    static List<Integer> find(WeaveContext ctx, MixinSpec.Handler h, MixinSpec.TargetMethod target, CodeModel code, MixinSpec.At at) {
        return find(ctx, h, target, code, at, null);
    }

    static List<Integer> find(WeaveContext ctx, MixinSpec.Handler h, MixinSpec.TargetMethod target, CodeModel code, MixinSpec.At at,
                              Filter filter) {
        Scan scan = new Scan(ctx, h, target, code);
        int[] range = scan.range(at);
        List<int[]> candidates = scan.candidates(at, range[0], range[1], filter);
        if (at.ordinal() >= 0) {
            List<int[]> chosen = new ArrayList<>();
            if (at.ordinal() < candidates.size()) {
                chosen.add(candidates.get(at.ordinal()));
            }
            candidates = chosen;
        }
        TreeSet<Integer> positions = new TreeSet<>();
        for (int[] c : candidates) {
            positions.add(scan.position(c[1], at));
        }
        return new ArrayList<>(positions);
    }

    static int superCallIndex(MixinSpec.TargetMethod target, CodeModel code) {
        if (!target.name().equals("<init>")) {
            return -1;
        }
        List<CodeElement> els = code.elementList();
        int depth = 0;
        for (int i = 0; i < els.size(); i++) {
            if (els.get(i) instanceof NewObjectInstruction) {
                depth++;
            } else if (els.get(i) instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")) {
                if (depth == 0) {
                    return i;
                }
                depth--;
            }
        }
        return -1;
    }

    static String describe(MixinSpec.At at) {
        return "@At(" + at.value() + (at.target().isEmpty() ? "" : ", target=" + at.target()) + ")";
    }

    static int canon(Instruction i) {
        if (i instanceof LoadInstruction l) {
            return switch (l.typeKind()) {
                case LONG -> 22;
                case FLOAT -> 23;
                case DOUBLE -> 24;
                case REFERENCE -> 25;
                default -> 21;
            };
        }
        if (i instanceof StoreInstruction s) {
            return switch (s.typeKind()) {
                case LONG -> 55;
                case FLOAT -> 56;
                case DOUBLE -> 57;
                case REFERENCE -> 58;
                default -> 54;
            };
        }
        if (i.opcode() == Opcode.GOTO_W) {
            return 167;
        }
        return i.opcode().bytecode();
    }

    static int opcodeNamed(String s) {
        return switch (s.trim().toUpperCase()) {
            case "GETSTATIC" -> 178;
            case "PUTSTATIC" -> 179;
            case "GETFIELD" -> 180;
            case "PUTFIELD" -> 181;
            default -> Integer.parseInt(s.trim());
        };
    }

    private static final java.util.Set<String> TRAILING = java.util.Set.of("HEAD", "CTOR_HEAD", "INVOKE_ASSIGN", "STORE");

    private static final class Scan {
        final WeaveContext ctx;
        final MixinSpec.Handler h;
        final MixinSpec.TargetMethod target;
        final CodeModel code;
        final List<CodeElement> els;
        final int[] ins;
        final int start;

        Scan(WeaveContext ctx, MixinSpec.Handler h, MixinSpec.TargetMethod target, CodeModel code) {
            this.ctx = ctx;
            this.h = h;
            this.target = target;
            this.code = code;
            this.els = code.elementList();
            int n = 0;
            int[] tmp = new int[els.size()];
            int from = Sugar.prologueEnd(els);
            this.start = from;
            for (int i = from; i < els.size(); i++) {
                if (els.get(i) instanceof Instruction) {
                    tmp[n++] = i;
                }
            }
            this.ins = java.util.Arrays.copyOf(tmp, n);
        }

        Instruction insn(int k) {
            return (Instruction) els.get(ins[k]);
        }

        int[] range(MixinSpec.At at) {
            int lo = 0;
            int hi = ins.length - 1;
            MixinSpec.Slice slice = pickSlice(at);
            if (slice != null) {
                if (slice.from() != null) {
                    lo = bound(slice.from(), "from");
                }
                if (slice.to() != null) {
                    hi = bound(slice.to(), "to");
                }
            }
            return new int[]{lo, hi};
        }

        MixinSpec.Slice pickSlice(MixinSpec.At at) {
            String id = sliceName(at);
            for (MixinSpec.Slice s : h.slices()) {
                if (s.id().equals(id)) {
                    return s;
                }
            }
            if (id.isEmpty() && h.slices().size() == 1) {
                return h.slices().get(0);
            }
            if (!id.isEmpty()) {
                throw ctx.error(h, "no slice with id '" + id + "' for " + describe(at));
            }
            return null;
        }

        String sliceName(MixinSpec.At at) {
            int idx = h.ats().indexOf(at);
            if (idx >= 0) {
                var raw = MixinSpec.list(MixinSpec.element(h.raw(), "at"));
                if (idx < raw.size() && raw.get(idx) instanceof java.lang.classfile.AnnotationValue.OfAnnotation oa) {
                    return MixinSpec.string(MixinSpec.element(oa.annotation(), "slice"), "");
                }
            }
            return "";
        }

        int bound(MixinSpec.At sliceAt, String which) {
            int[] full = {0, ins.length - 1};
            List<int[]> c = candidates(sliceAt, full[0], full[1], null);
            if (sliceAt.ordinal() >= 0) {
                c = sliceAt.ordinal() < c.size() ? List.of(c.get(sliceAt.ordinal())) : List.of();
            }
            if (c.isEmpty()) {
                throw ctx.error(h, "slice " + which + " " + describe(sliceAt) + " matched no instruction");
            }
            if (sliceAt.selector().equals("ONE") && c.size() > 1) {
                throw ctx.error(h, "slice " + which + " " + describe(sliceAt) + " requires 1 result but found " + c.size());
            }
            int k = c.get(sliceAt.selector().equals("LAST") ? c.size() - 1 : 0)[1];
            k = switch (sliceAt.shift()) {
                case "BEFORE" -> k - 1;
                case "AFTER" -> k + 1;
                case "BY" -> k + sliceAt.by();
                default -> k;
            };
            return Math.max(0, Math.min(ins.length - 1, k));
        }

        int position(int k, MixinSpec.At at) {
            int idx = switch (at.shift()) {
                case "BEFORE" -> k - 1;
                case "BY" -> k + at.by();
                default -> k;
            };
            if (at.shift().equals("AFTER")) {
                if (insn(k) instanceof ReturnInstruction || insn(k) instanceof ThrowInstruction) {
                    throw ctx.error(h, "shift AFTER cannot be applied to " + describe(at) + " because the point is a method exit");
                }
                return ins[k] + 1;
            }
            if (idx < 0 || idx >= ins.length) {
                throw ctx.error(h, "shift of " + describe(at) + " leaves the method body");
            }
            // These points follow an instruction. A loop may begin right there, and code added past its label would run on every pass.
            if (at.shift().equals("NONE") && TRAILING.contains(at.value())) {
                return idx == 0 ? start : ins[idx - 1] + 1;
            }
            return ins[idx];
        }

        List<int[]> candidates(MixinSpec.At at, int lo, int hi, Filter filter) {
            List<int[]> out = new ArrayList<>();
            if (ins.length == 0) {
                return out;
            }
            String value = at.value();
            switch (value) {
                case "HEAD" -> {
                    int first = lo;
                    int sup = superCallIndex(target, code);
                    if (sup >= 0) {
                        for (int k = 0; k < ins.length; k++) {
                            if (ins[k] == sup) {
                                first = Math.max(lo, k + 1);
                            }
                        }
                    }
                    if (first <= hi) {
                        out.add(new int[]{first, first});
                    }
                }
                case "CTOR_HEAD" -> ctorHead(at, lo, hi, out);
                case "RETURN", "TAIL" -> {
                    for (int k = lo; k <= hi; k++) {
                        if (insn(k) instanceof ReturnInstruction) {
                            out.add(new int[]{k, k});
                        }
                    }
                    if (value.equals("TAIL") && out.size() > 1) {
                        int[] last = out.get(out.size() - 1);
                        out.clear();
                        out.add(last);
                    }
                }
                case "THROW" -> {
                    for (int k = lo; k <= hi; k++) {
                        if (insn(k) instanceof ThrowInstruction) {
                            out.add(new int[]{k, k});
                        }
                    }
                }
                case "INVOKE", "INVOKE_ASSIGN", "INVOKE_STRING" -> invokes(at, lo, hi, out);
                case "FIELD" -> fields(at, lo, hi, out);
                case "NEW" -> news(at, lo, hi, out);
                case "JUMP" -> {
                    for (int k = lo; k <= hi; k++) {
                        if (insn(k) instanceof BranchInstruction b && (at.opcode() < 0 || canon(b) == at.opcode())) {
                            out.add(new int[]{k, k});
                        }
                    }
                }
                case "LOAD" -> {
                    for (int k = lo; k <= hi; k++) {
                        if (insn(k) instanceof LoadInstruction l && (at.opcode() < 0 || canon(l) == at.opcode())) {
                            out.add(new int[]{k, k});
                        }
                    }
                }
                case "STORE" -> {
                    for (int k = lo; k <= hi; k++) {
                        if (insn(k) instanceof StoreInstruction s && (at.opcode() < 0 || canon(s) == at.opcode())) {
                            if (k + 1 >= ins.length) {
                                throw ctx.error(h, "STORE at the end of the method has no following instruction");
                            }
                            out.add(new int[]{k, k + 1});
                        }
                    }
                }
                case "CONSTANT" -> constants(at, lo, hi, out);
                case ExpressionMatcher.VALUE -> expression(at, lo, hi, out);
                default -> throw ctx.error(h, "unsupported injection point '" + value + "'");
            }
            if (filter != null) {
                out.removeIf(c -> !filter.accept(ins[c[0]], insn(c[0])));
            }
            return out;
        }

        void ctorHead(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            String enforce = "DEFAULT";
            for (String a : at.args()) {
                String[] kv = a.split("=", 2);
                if (kv.length == 2 && kv[0].trim().equals("enforce")) {
                    enforce = kv[1].trim();
                }
            }
            if (!List.of("DEFAULT", "POST_DELEGATE", "POST_INIT", "PRE_BODY").contains(enforce)) {
                throw ctx.error(h, "unknown CTOR_HEAD enforce value '" + enforce + "'");
            }
            if (!target.name().equals("<init>")) {
                if (lo <= hi) {
                    out.add(new int[]{lo, lo});
                }
                return;
            }
            int sup = superCallIndex(target, code);
            int delegateNext = -1;
            for (int k = 0; k < ins.length; k++) {
                if (ins[k] == sup) {
                    delegateNext = k + 1;
                }
            }
            if (delegateNext < 0 || delegateNext >= ins.length) {
                if (!enforce.equals("POST_DELEGATE") && lo <= hi) {
                    out.add(new int[]{lo, lo});
                }
                return;
            }
            int point = delegateNext;
            if (!enforce.equals("POST_DELEGATE")) {
                point = afterInitialisers(delegateNext);
            }
            if (point >= lo && point <= hi) {
                out.add(new int[]{point, point});
            }
        }

        int afterInitialisers(int from) {
            String self = ctx.target.thisClass().asInternalName();
            int point = from;
            boolean simple = true;
            for (int k = from; k < ins.length; k++) {
                Instruction i = insn(k);
                if (i instanceof LoadInstruction l && l.slot() != 0 || i instanceof StoreInstruction) {
                    simple = false;
                }
                if (i instanceof ReturnInstruction || i instanceof ThrowInstruction) {
                    break;
                }
                if (i instanceof FieldInstruction f && f.opcode() == Opcode.PUTFIELD) {
                    if (!simple || !f.owner().asInternalName().equals(self)) {
                        break;
                    }
                    point = k + 1;
                }
            }
            return point;
        }

        void expression(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            MixinSpec.Slice slice = pickSlice(at);
            MixinSpec.Handler scoped = new MixinSpec.Handler(h.annotation(), h.mixin(), h.method(), h.newName(), h.isStatic(), h.selectors(),
                    h.ats(), slice == null ? List.of() : List.of(slice), h.raw());
            for (int element : ExpressionMatcher.find(code, scoped, at.withOrdinal(-1))) {
                int k = java.util.Arrays.binarySearch(ins, element);
                if (k >= lo && k <= hi) {
                    out.add(new int[]{k, k});
                }
            }
        }

        Member member(MixinSpec.At at, boolean field) {
            if (at.target().isEmpty()) {
                throw ctx.error(h, at.value() + " requires a target");
            }
            return Member.parse(at.target(), field);
        }

        void invokes(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            Member m = member(at, false);
            String ldc = null;
            if (at.value().equals("INVOKE_STRING")) {
                for (String a : at.args()) {
                    String[] kv = a.split("=", 2);
                    if (kv.length == 2 && (kv[0].trim().equals("ldc") || kv[0].trim().equals("class") || kv[0].trim().equals("string"))) {
                        ldc = kv[1];
                    }
                }
                if (ldc == null) {
                    throw ctx.error(h, "INVOKE_STRING requires args ldc=<string> or class=<string>");
                }
            }
            for (int k = lo; k <= hi; k++) {
                if (!(insn(k) instanceof InvokeInstruction inv)) {
                    continue;
                }
                if (at.opcode() >= 0 && inv.opcode().bytecode() != at.opcode()) {
                    continue;
                }
                if (!m.matches(CallSites.ownerOf(inv), inv.name().stringValue(), inv.type().stringValue())) {
                    continue;
                }
                switch (at.value()) {
                    case "INVOKE" -> out.add(new int[]{k, k});
                    case "INVOKE_ASSIGN" -> {
                        // After a store to a local if one follows, otherwise right after the call, with its result still on the stack.
                        if (!inv.typeSymbol().returnType().descriptorString().equals("V") && k + 1 < ins.length) {
                            int after = insn(k + 1) instanceof StoreInstruction && k + 2 < ins.length ? k + 2 : k + 1;
                            out.add(new int[]{k, after});
                        }
                    }
                    default -> {
                        if (k > 0 && insn(k - 1) instanceof ConstantInstruction ci && ci.constantValue() instanceof String s && s.equals(ldc)) {
                            out.add(new int[]{k, k});
                        }
                    }
                }
            }
        }

        void fields(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            Member m = member(at, true);
            int opcode = at.opcode();
            for (String a : at.args()) {
                String[] kv = a.split("=", 2);
                String key = kv[0].trim();
                if (key.equals("opcode") && kv.length == 2) {
                    opcode = opcodeNamed(kv[1]);
                } else if (key.equals("array") || key.equals("index") || key.equals("fuzz")) {
                    throw ctx.error(h, "FIELD args '" + key + "' (array access matching) are not supported");
                }
            }
            for (int k = lo; k <= hi; k++) {
                if (insn(k) instanceof FieldInstruction f && (opcode < 0 || f.opcode().bytecode() == opcode)
                        && m.matches(f.owner().asInternalName(), f.name().stringValue(), f.type().stringValue())) {
                    out.add(new int[]{k, k});
                }
            }
        }

        void news(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            NewTarget nt = NewTarget.parse(at.target());
            List<Integer> open = new ArrayList<>();
            for (int k = 0; k < ins.length; k++) {
                if (insn(k) instanceof NewObjectInstruction) {
                    open.add(k);
                } else if (insn(k) instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")
                        && !open.isEmpty()) {
                    int start = open.remove(open.size() - 1);
                    if (start < lo || start > hi) {
                        continue;
                    }
                    NewObjectInstruction no = (NewObjectInstruction) insn(start);
                    if (!nt.matches(no.className().asInternalName(), inv.type().stringValue())) {
                        continue;
                    }
                    out.add(new int[]{start, start});
                }
            }
            out.sort((a, b) -> Integer.compare(a[0], b[0]));
        }

        void constants(MixinSpec.At at, int lo, int hi, List<int[]> out) {
            ConstantDesc wanted = null;
            boolean wantNull = false;
            boolean any = false;
            List<String> zero = new ArrayList<>();
            for (String a : at.args()) {
                String[] kv = a.split("=", 2);
                if (kv.length != 2) {
                    continue;
                }
                String key = kv[0].trim();
                String val = kv[1];
                try {
                    switch (key) {
                        case "nullValue" -> {
                            wantNull = Boolean.parseBoolean(val.trim());
                            any = any || wantNull;
                        }
                        case "intValue" -> {
                            wanted = Integer.valueOf(val.trim());
                            any = true;
                        }
                        case "longValue" -> {
                            wanted = Long.valueOf(val.trim());
                            any = true;
                        }
                        case "floatValue" -> {
                            wanted = Float.valueOf(val.trim());
                            any = true;
                        }
                        case "doubleValue" -> {
                            wanted = Double.valueOf(val.trim());
                            any = true;
                        }
                        case "stringValue" -> {
                            wanted = val;
                            any = true;
                        }
                        case "classValue" -> {
                            String c = val.trim();
                            wanted = c.startsWith("L") && c.endsWith(";") ? ClassDesc.ofDescriptor(c) : ClassDesc.ofInternalName(c.replace('.', '/'));
                            any = true;
                        }
                        case "expandZeroConditions" -> {
                            for (String z : val.split(",")) {
                                zero.add(z.trim());
                            }
                        }
                        default -> {
                        }
                    }
                } catch (RuntimeException e) {
                    throw ctx.error(h, "bad CONSTANT argument '" + a + "'");
                }
            }
            if (!any) {
                throw ctx.error(h, "CONSTANT requires one of nullValue, intValue, longValue, floatValue, doubleValue, stringValue, classValue");
            }
            for (int k = lo; k <= hi; k++) {
                Instruction i = insn(k);
                if (i instanceof ConstantInstruction ci) {
                    boolean isNull = ci.opcode() == Opcode.ACONST_NULL;
                    if (wantNull ? isNull : (!isNull && wanted != null && wanted.equals(ci.constantValue()))) {
                        out.add(new int[]{k, k});
                    }
                } else if (i instanceof BranchInstruction b && wanted instanceof Integer w && w == 0 && !zero.isEmpty()) {
                    if (zeroMatches(b.opcode(), zero)) {
                        out.add(new int[]{k, k});
                    }
                }
            }
        }

        static boolean zeroMatches(Opcode op, List<String> conditions) {
            for (String c : conditions) {
                boolean hit = switch (c) {
                    case "LESS_THAN_ZERO" -> op == Opcode.IFLT || op == Opcode.IFGE;
                    case "LESS_THAN_OR_EQUAL_TO_ZERO" -> op == Opcode.IFLE || op == Opcode.IFGT;
                    case "GREATER_THAN_OR_EQUAL_TO_ZERO" -> op == Opcode.IFGE || op == Opcode.IFLT;
                    case "GREATER_THAN_ZERO" -> op == Opcode.IFGT || op == Opcode.IFLE;
                    default -> false;
                };
                if (hit) {
                    return true;
                }
            }
            return false;
        }
    }
}
