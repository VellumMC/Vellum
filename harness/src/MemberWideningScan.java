import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

final class MemberWideningScan {
    private MemberWideningScan() {
    }

    static final int PUBLIC = 0x1;
    static final int PRIVATE = 0x2;
    static final int PROTECTED = 0x4;
    static final int STATIC = 0x8;
    static final int FINAL = 0x10;

    record Info(String name, int flags, String superName, List<String> interfaces, Map<String, Integer> fields, Map<String, Integer> methods) {
    }

    record Found(Info owner, boolean field, String name, String desc, int flags) {
        String key() {
            return (field ? "f|" : "m|") + name + "|" + desc;
        }
    }

    enum Kind { FIELD, INVOKE, TYPE }

    record Ref(Kind kind, String owner, String name, String desc, boolean put, boolean isStatic, boolean special) {
    }

    static final class Hierarchy {
        private final Function<String, byte[]> source;
        private final Map<String, Optional<Info>> cache = new ConcurrentHashMap<>();

        Hierarchy(Function<String, byte[]> source) {
            this.source = source;
        }

        static Hierarchy of(ClassLoader loader) {
            return new Hierarchy(name -> {
                try {
                    String path = name + ".class";
                    java.net.URL u = loader instanceof java.net.URLClassLoader ucl ? ucl.findResource(path) : loader.getResource(path);
                    if (u == null) {
                        return null;
                    }
                    try (var in = u.openStream()) {
                        return in.readAllBytes();
                    }
                } catch (java.io.IOException e) {
                    return null;
                }
            });
        }

        Info info(String name) {
            if (name == null || name.startsWith("[") || name.startsWith("java/")) {
                return null;
            }
            Optional<Info> c = cache.get(name);
            if (c == null) {
                c = Optional.ofNullable(read(name));
                cache.put(name, c);
            }
            return c.orElse(null);
        }

        private Info read(String name) {
            byte[] b = source.apply(name);
            if (b == null) {
                return null;
            }
            ClassModel m = ClassFile.of().parse(b);
            Map<String, Integer> fields = new HashMap<>();
            for (FieldModel f : m.fields()) {
                fields.put(f.fieldName().stringValue() + "|" + f.fieldType().stringValue(), f.flags().flagsMask());
            }
            Map<String, Integer> methods = new HashMap<>();
            for (MethodModel mm : m.methods()) {
                methods.put(mm.methodName().stringValue() + "|" + mm.methodType().stringValue(), mm.flags().flagsMask());
            }
            List<String> ifs = new ArrayList<>();
            m.interfaces().forEach(i -> ifs.add(i.asInternalName()));
            return new Info(name, m.flags().flagsMask(), m.superclass().map(s -> s.asInternalName()).orElse(null), ifs, fields, methods);
        }

        Found field(String owner, String name, String desc) {
            Info c = info(owner);
            if (c == null) {
                return null;
            }
            Integer f = c.fields().get(name + "|" + desc);
            if (f != null) {
                return new Found(c, true, name, desc, f);
            }
            for (String i : c.interfaces()) {
                Found r = field(i, name, desc);
                if (r != null) {
                    return r;
                }
            }
            return c.superName() == null ? null : field(c.superName(), name, desc);
        }

        Found method(String owner, String name, String desc) {
            for (Info c = info(owner); c != null; c = info(c.superName())) {
                Integer f = c.methods().get(name + "|" + desc);
                if (f != null) {
                    return new Found(c, false, name, desc, f);
                }
            }
            return interfaceMethod(owner, name, desc);
        }

        private Found interfaceMethod(String owner, String name, String desc) {
            for (Info c = info(owner); c != null; c = info(c.superName())) {
                for (String i : c.interfaces()) {
                    Info ii = info(i);
                    if (ii == null) {
                        continue;
                    }
                    Integer f = ii.methods().get(name + "|" + desc);
                    if (f != null) {
                        return new Found(ii, false, name, desc, f);
                    }
                    Found r = interfaceMethod(i, name, desc);
                    if (r != null) {
                        return r;
                    }
                }
            }
            return null;
        }

        boolean subclass(String c, String sup) {
            for (Info i = info(c); i != null; i = info(i.superName())) {
                if (i.name().equals(sup)) {
                    return true;
                }
            }
            return false;
        }
    }

    static String packageOf(String internal) {
        int i = internal.lastIndexOf('/');
        return i < 0 ? "" : internal.substring(0, i);
    }

    static String outermost(String internal) {
        int i = internal.indexOf('$');
        return i < 0 ? internal : internal.substring(0, i);
    }

    static List<Ref> refs(ClassModel model, boolean skipInit, Function<MethodModel, Boolean> only) {
        List<Ref> out = new ArrayList<>();
        for (MethodModel m : model.methods()) {
            if (m.code().isEmpty() || skipInit && m.methodName().stringValue().startsWith("<") || only != null && !only.apply(m)) {
                continue;
            }
            for (CodeElement e : m.code().get()) {
                if (e instanceof FieldInstruction f) {
                    Opcode op = f.opcode();
                    out.add(new Ref(Kind.FIELD, f.owner().asInternalName(), f.name().stringValue(), f.type().stringValue(),
                            op == Opcode.PUTFIELD || op == Opcode.PUTSTATIC, op == Opcode.GETSTATIC || op == Opcode.PUTSTATIC, false));
                } else if (e instanceof InvokeInstruction i) {
                    Opcode op = i.opcode();
                    out.add(new Ref(Kind.INVOKE, i.owner().asInternalName(), i.name().stringValue(), i.type().stringValue(), false,
                            op == Opcode.INVOKESTATIC, op == Opcode.INVOKESPECIAL));
                } else if (e instanceof TypeCheckInstruction t) {
                    out.add(new Ref(Kind.TYPE, t.type().asInternalName(), "", "", false, false, false));
                } else if (e instanceof NewObjectInstruction n) {
                    out.add(new Ref(Kind.TYPE, n.className().asInternalName(), "", "", false, false, false));
                }
            }
        }
        return out;
    }
}
