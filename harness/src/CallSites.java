import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.util.ArrayList;
import java.util.List;

final class CallSites {
    private CallSites() {
    }

    record Selector(String owner, String name, String desc) {
    }

    static Selector parse(String target) {
        String owner = null;
        String rest = target;
        if (rest.startsWith("L") && rest.indexOf(';') > 0) {
            owner = rest.substring(1, rest.indexOf(';'));
            rest = rest.substring(rest.indexOf(';') + 1);
        } else {
            int paren = rest.indexOf('(');
            int dot = rest.indexOf('.');
            if (dot > 0 && (paren < 0 || dot < paren)) {
                owner = rest.substring(0, dot).replace('.', '/');
                rest = rest.substring(dot + 1);
            }
        }
        int paren = rest.indexOf('(');
        int colon = rest.indexOf(':');
        if (paren >= 0) {
            return new Selector(owner, rest.substring(0, paren), rest.substring(paren));
        }
        if (colon >= 0) {
            return new Selector(owner, rest.substring(0, colon), rest.substring(colon + 1));
        }
        return new Selector(owner, rest, null);
    }

    static String ownerOf(InvokeInstruction i) {
        String owner = i.owner().asInternalName();
        if (i.opcode() == Opcode.INVOKESTATIC && owner.equals("BootLoop")) {
            return switch (i.name().stringValue()) {
                case "SDL_Init", "SDL_Quit" -> "org/lwjgl/sdl/SDLInit";
                case "SDL_CreateWindow", "SDL_DestroyWindow", "SDL_GL_LoadLibrary", "SDL_GL_UnloadLibrary" -> "org/lwjgl/sdl/SDLVideo";
                case "exit" -> "java/lang/System";
                default -> owner;
            };
        }
        return owner;
    }

    static boolean matchesInvoke(InvokeInstruction i, Selector s) {
        return (s.owner() == null || s.owner().equals(ownerOf(i))) && s.name().equals(i.name().stringValue())
                && (s.desc() == null || s.desc().equals(i.type().stringValue()));
    }

    private static boolean compatible(Selector a, Selector b) {
        return a.name().equals(b.name()) && (a.owner() == null || b.owner() == null || a.owner().equals(b.owner()))
                && (a.desc() == null || b.desc() == null || a.desc().equals(b.desc()));
    }

    static boolean redirectCall(InvokeInstruction inv) {
        WeaveContext ctx = WeaveContext.current();
        if (ctx == null || inv.opcode() == Opcode.INVOKESTATIC || !inv.owner().asInternalName().equals(ctx.target.thisClass().asInternalName())) {
            return false;
        }
        for (MixinSpec.Handler r : ctx.handlers()) {
            if (r.annotation().equals(MixinSpec.REDIRECT) && inv.name().equalsString(r.newName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean redirected(InvokeInstruction inv, Selector sel) {
        WeaveContext ctx = WeaveContext.current();
        if (ctx == null || !inv.owner().asInternalName().equals(ctx.target.thisClass().asInternalName())) {
            return false;
        }
        for (MixinSpec.Handler r : ctx.handlers()) {
            if (r.annotation().equals(MixinSpec.REDIRECT) && inv.name().equalsString(r.newName())) {
                for (MixinSpec.At at : r.ats()) {
                    if (at.value().equals("INVOKE") && !at.target().isEmpty() && compatible(parse(at.target()), sel)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean matchesField(FieldInstruction f, Selector s) {
        return (s.owner() == null || s.owner().equals(f.owner().asInternalName())) && s.name().equals(f.name().stringValue())
                && (s.desc() == null || s.desc().equals(f.type().stringValue()));
    }

    static int[] range(CodeModel code, List<MixinSpec.Slice> slices) {
        List<CodeElement> els = code.elementList();
        int from = 0;
        int to = els.size();
        if (!slices.isEmpty()) {
            MixinSpec.Slice s = slices.get(0);
            if (s.from() != null) {
                from = boundary(code, s.from(), true);
            }
            if (s.to() != null) {
                to = boundary(code, s.to(), false);
            }
        }
        return new int[]{from, to};
    }

    static int boundary(CodeModel code, MixinSpec.At at, boolean isFrom) {
        List<CodeElement> els = code.elementList();
        switch (at.value()) {
            case "HEAD":
                return 0;
            case "TAIL":
                return els.size();
            default:
                List<Integer> found = find(code, at, List.of());
                if (found.isEmpty()) {
                    return isFrom ? els.size() : 0;
                }
                if (at.selector().equals("ONE") && found.size() > 1) {
                    throw new MixinSpec.MixinError("slice delimiter " + at.value() + " requires 1 result but found " + found.size());
                }
                int pick = at.selector().equals("LAST") ? found.get(found.size() - 1) : found.get(0);
                return isFrom ? pick : pick + 1;
        }
    }

    static List<Integer> find(CodeModel code, MixinSpec.Handler h, MixinSpec.At at) {
        if (at.value().equals(ExpressionMatcher.VALUE)) {
            return ExpressionMatcher.find(code, h, at);
        }
        return find(code, at, h.slices());
    }

    static List<Integer> find(CodeModel code, MixinSpec.At at, List<MixinSpec.Slice> slices) {
        List<CodeElement> els = code.elementList();
        int[] r = range(code, slices);
        Selector sel = at.target().isEmpty() || at.value().equals("NEW") ? null : parse(at.target());
        InjectionPoints.NewTarget newTarget = at.value().equals("NEW") ? InjectionPoints.NewTarget.parse(at.target()) : null;
        java.util.Map<Integer, String> ctors = newTarget == null ? java.util.Map.of() : constructors(els);
        List<Integer> out = new ArrayList<>();
        for (int i = r[0]; i < r[1]; i++) {
            CodeElement e = els.get(i);
            boolean hit = switch (at.value()) {
                case "INVOKE" -> e instanceof InvokeInstruction inv && (sel == null || matchesInvoke(inv, sel) || redirected(inv, sel));
                case "FIELD" -> e instanceof FieldInstruction f && (sel == null || matchesField(f, sel)) && fieldOpcode(f, at);
                case "NEW" -> e instanceof NewObjectInstruction n && newClassArg(at, n) && ctors.containsKey(i)
                        && newTarget.matches(n.className().asInternalName(), ctors.get(i));
                case "INSTANCEOF" -> e instanceof TypeCheckInstruction t && t.opcode() == Opcode.INSTANCEOF
                        && (sel == null || sel.name().equals(t.type().asInternalName()));
                case "RETURN" -> e instanceof ReturnInstruction;
                case "CONSTANT" -> e instanceof ConstantInstruction ci && constantMatches(ci, at);
                default -> false;
            };
            if (hit) {
                out.add(i);
            }
        }
        if (at.ordinal() >= 0) {
            return at.ordinal() < out.size() ? List.of(out.get(at.ordinal())) : List.of();
        }
        return out;
    }

    static java.util.Map<Integer, String> constructors(List<CodeElement> els) {
        java.util.Map<Integer, String> out = new java.util.HashMap<>();
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < els.size(); i++) {
            if (els.get(i) instanceof NewObjectInstruction) {
                open.add(i);
            } else if (els.get(i) instanceof InvokeInstruction inv && inv.opcode() == Opcode.INVOKESPECIAL && inv.name().equalsString("<init>")
                    && !open.isEmpty()) {
                out.put(open.remove(open.size() - 1), inv.type().stringValue());
            }
        }
        return out;
    }

    static boolean newClassArg(MixinSpec.At at, NewObjectInstruction n) {
        for (String a : at.args()) {
            if (a.startsWith("class=")) {
                return a.substring(6).replace('.', '/').equals(n.className().asInternalName());
            }
        }
        return true;
    }

    static boolean fieldOpcode(FieldInstruction f, MixinSpec.At at) {
        for (String a : at.args()) {
            if (a.startsWith("opcode=")) {
                return f.opcode().name().equals(a.substring(7));
            }
        }
        if (at.opcode() >= 0) {
            return f.opcode().bytecode() == at.opcode();
        }
        return true;
    }

    static boolean constantMatches(ConstantInstruction ci, MixinSpec.At at) {
        if (at.args().isEmpty()) {
            return true;
        }
        Object v = ci.constantValue();
        for (String a : at.args()) {
            int eq = a.indexOf('=');
            String key = eq < 0 ? a : a.substring(0, eq);
            String val = eq < 0 ? "" : a.substring(eq + 1);
            boolean ok = switch (key) {
                case "intValue" -> v instanceof Integer i && i == Integer.parseInt(val);
                case "longValue" -> v instanceof Long l && l == Long.parseLong(val);
                case "floatValue" -> v instanceof Float f && f == Float.parseFloat(val);
                case "doubleValue" -> v instanceof Double d && d == Double.parseDouble(val);
                case "stringValue" -> v instanceof String s && s.equals(val);
                case "nullValue" -> v == java.lang.constant.ConstantDescs.NULL;
                default -> true;
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }
}
