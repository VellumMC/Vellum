import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

final class MemberWidening {
    private final Set<String> classes = ConcurrentHashMap.newKeySet();
    private final Map<String, Set<String>> members = new ConcurrentHashMap<>();
    private final Set<String> mutable = ConcurrentHashMap.newKeySet();
    private volatile AccessWidener built;
    private volatile MemberWideningScan.Hierarchy hierarchy;

    volatile ClassLoader loader;

    MemberWidening() {
    }

    MemberWidening(ClassLoader loader) {
        this.loader = loader;
    }

    MemberWideningScan.Hierarchy hierarchy() {
        MemberWideningScan.Hierarchy h = hierarchy;
        if (h == null && loader != null) {
            h = MemberWideningScan.Hierarchy.of(loader);
            hierarchy = h;
        }
        return h;
    }

    Set<String> widenedClasses() {
        return new TreeSet<>(classes);
    }

    Set<String> widenedMembers(String cls) {
        return new TreeSet<>(members.getOrDefault(cls, Set.of()));
    }

    boolean covers(MemberWidening o) {
        if (!classes.containsAll(o.classes)) {
            return false;
        }
        for (var e : o.members.entrySet()) {
            if (!members.getOrDefault(e.getKey(), Set.of()).containsAll(e.getValue())) {
                return false;
            }
        }
        return true;
    }

    boolean isEmpty() {
        return classes.isEmpty() && members.isEmpty();
    }

    static byte[] apply(byte[] bytes, String dottedName, MixinWeaver.Registry registry) {
        return registry == null ? bytes : registry.widening.apply(bytes, dottedName.replace('.', '/'));
    }

    byte[] apply(byte[] bytes, String internalName) {
        if (!classes.contains(internalName) && !members.containsKey(internalName)) {
            return bytes;
        }
        return aw().apply(bytes, internalName);
    }

    private synchronized AccessWidener aw() {
        AccessWidener a = built;
        if (a == null) {
            a = new AccessWidener();
            for (String c : classes) {
                a.addClass(c, "accessible");
            }
            for (var e : members.entrySet()) {
                for (String k : e.getValue()) {
                    String[] p = k.split("\\|");
                    a.addMember(e.getKey(), p[0].equals("f"), p[1], p[2], mutable.contains(e.getKey() + "|" + k) ? "accessible+mutable" : "accessible");
                }
            }
            built = a;
        }
        return a;
    }

    private void widenClass(String c) {
        if (classes.add(c)) {
            built = null;
        }
    }

    private void widenMember(MemberWideningScan.Found f, boolean mut) {
        String cls = f.owner().name();
        if (members.computeIfAbsent(cls, k -> ConcurrentHashMap.newKeySet()).add(f.key())) {
            built = null;
        }
        if (mut && mutable.add(cls + "|" + f.key())) {
            built = null;
        }
    }

    private int effective(String cls, String key, int flags) {
        if (members.getOrDefault(cls, Set.of()).contains(key)) {
            flags = (flags & ~(MemberWideningScan.PRIVATE | MemberWideningScan.PROTECTED)) | MemberWideningScan.PUBLIC;
        }
        return flags;
    }

    private int effectiveClass(MemberWideningScan.Info c) {
        return classes.contains(c.name()) ? c.flags() | MemberWideningScan.PUBLIC : c.flags();
    }

    private boolean effectiveFinal(MemberWideningScan.Found f) {
        return (f.flags() & MemberWideningScan.FINAL) != 0 && !mutable.contains(f.owner().name() + "|" + f.key());
    }

    void collect(MixinSpec.MixinInfo info) {
        MemberWideningScan.Hierarchy h = hierarchy();
        if (h == null) {
            return;
        }
        String self = MixinSpec.className(info.desc);
        List<MemberWideningScan.Ref> refs = MemberWideningScan.refs(info.model, true, null);
        for (String target : info.targets) {
            String t = target.replace('.', '/');
            if (h.info(t) == null) {
                continue;
            }
            for (MemberWideningScan.Ref r : refs) {
                String owner = r.owner().equals(self) ? t : r.owner();
                MemberWideningScan.Info oi = h.info(owner);
                if (oi == null) {
                    continue;
                }
                if (!classAccessible(t, oi, this)) {
                    widenClass(owner);
                }
                if (r.kind() == MemberWideningScan.Kind.TYPE) {
                    continue;
                }
                MemberWideningScan.Found f = r.kind() == MemberWideningScan.Kind.FIELD ? h.field(owner, r.name(), r.desc())
                        : h.method(owner, r.name(), r.desc());
                if (f == null || f.owner().name().equals(t)) {
                    continue;
                }
                boolean needsMutable = r.put() && (f.flags() & MemberWideningScan.FINAL) != 0 && effectiveFinal(f);
                if (!legal(h, t, owner, r, f, this) || needsMutable) {
                    widenMember(f, needsMutable);
                }
            }
        }
    }

    private static boolean classAccessible(String ctx, MemberWideningScan.Info c, MemberWidening w) {
        int flags = w == null ? c.flags() : w.effectiveClass(c);
        return c.name().equals(ctx) || (flags & MemberWideningScan.PUBLIC) != 0
                || MemberWideningScan.packageOf(c.name()).equals(MemberWideningScan.packageOf(ctx));
    }

    private static boolean legal(MemberWideningScan.Hierarchy h, String ctx, String owner, MemberWideningScan.Ref r,
                                 MemberWideningScan.Found f, MemberWidening w) {
        String declaring = f.owner().name();
        int flags = w == null ? f.flags() : w.effective(declaring, f.key(), f.flags());
        if (declaring.equals(ctx) || (flags & MemberWideningScan.PUBLIC) != 0) {
            return true;
        }
        if ((flags & MemberWideningScan.PRIVATE) != 0) {
            return MemberWideningScan.outermost(declaring).equals(MemberWideningScan.outermost(ctx));
        }
        if (MemberWideningScan.packageOf(declaring).equals(MemberWideningScan.packageOf(ctx))) {
            return true;
        }
        if ((flags & MemberWideningScan.PROTECTED) == 0 || !h.subclass(ctx, declaring) || f.name().equals("<init>")) {
            return false;
        }
        return (flags & MemberWideningScan.STATIC) != 0 || r.special() || h.subclass(owner, ctx);
    }

    static List<String> violations(MemberWideningScan.Hierarchy h, byte[] woven, byte[] original, String ctx, MemberWidening w) {
        ClassFile cf = ClassFile.of();
        ClassModel orig = cf.parse(original);
        Set<String> known = new HashSet<>();
        for (MethodModel m : orig.methods()) {
            known.add(m.methodName().stringValue() + m.methodType().stringValue());
        }
        ClassModel now = cf.parse(woven);
        Set<String> out = new TreeSet<>();
        for (MemberWideningScan.Ref r : MemberWideningScan.refs(now, false,
                m -> !known.contains(m.methodName().stringValue() + m.methodType().stringValue()))) {
            MemberWideningScan.Info oi = h.info(r.owner());
            if (oi == null) {
                continue;
            }
            if (!classAccessible(ctx, oi, w)) {
                out.add("class " + r.owner());
            }
            if (r.kind() == MemberWideningScan.Kind.TYPE) {
                continue;
            }
            MemberWideningScan.Found f = r.kind() == MemberWideningScan.Kind.FIELD ? h.field(r.owner(), r.name(), r.desc())
                    : h.method(r.owner(), r.name(), r.desc());
            if (f == null || f.owner().name().equals(ctx)) {
                continue;
            }
            if (!legal(h, ctx, r.owner(), r, f, w)) {
                out.add((r.kind() == MemberWideningScan.Kind.FIELD ? "field " : "method ") + r.owner() + "." + r.name() + r.desc()
                        + " in " + f.owner().name());
            } else if (r.put() && (f.flags() & MemberWideningScan.FINAL) != 0 && (w == null || w.effectiveFinal(f))) {
                out.add("final field " + r.owner() + "." + r.name());
            }
        }
        return new ArrayList<>(out);
    }
}
