package vellum.link;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicCallSiteDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class Shells {
    private Shells() {
    }

    static final ClassDesc LINKER = ClassDesc.of("vellum.link.Linker");

    public static String key(String name, String desc) {
        return name + desc;
    }

    static boolean swappable(ClassModel cm, MethodModel m) {
        String n = m.methodName().stringValue();
        return !n.startsWith("<") && !n.startsWith("vellum$super$") && !n.startsWith("vellum$acc$") && m.code().isPresent()
                && !m.flags().has(java.lang.reflect.AccessFlag.ABSTRACT) && !m.flags().has(java.lang.reflect.AccessFlag.NATIVE)
                && !m.flags().has(java.lang.reflect.AccessFlag.BRIDGE);
    }

    public static boolean shellable(ClassModel cm) {
        if (cm.flags().has(java.lang.reflect.AccessFlag.INTERFACE) || cm.flags().has(java.lang.reflect.AccessFlag.MODULE)) {
            return false;
        }
        for (MethodModel m : cm.methods()) {
            if (swappable(cm, m)) {
                return true;
            }
        }
        return false;
    }

    static String implName(MethodModel m) {
        String n = m.methodName().stringValue();
        return m.flags().has(java.lang.reflect.AccessFlag.STATIC) ? n : n + "$$i";
    }

    static MethodTypeDesc implType(ClassDesc self, MethodModel m) {
        MethodTypeDesc t = m.methodTypeSymbol();
        return m.flags().has(java.lang.reflect.AccessFlag.STATIC) ? t : t.insertParameterTypes(0, self);
    }

    static String bridgeName(String owner, String name, String desc) {
        return "vellum$super$" + name.replaceAll("[^A-Za-z0-9_]", "_") + "$" + Integer.toHexString((owner + "." + name + desc).hashCode());
    }

    record SuperCall(String owner, String name, String desc, boolean isInterface) {
    }

    record Accessor(Opcode op, String owner, String name, String desc) {
    }

    record Declared(int flags, String owner) {
    }

    record Info(String superName, Map<String, Integer> methods, Map<String, Integer> fields) {
    }

    static final Info MISSING = new Info(null, Map.of(), Map.of());

    public static final class Hierarchy {
        final ClassLoader loader;
        final ClassLoader fallback;
        final Map<String, Info> infos = new java.util.concurrent.ConcurrentHashMap<>();
        final ClassFile classFile;

        public Hierarchy(ClassLoader loader, ClassLoader fallback) {
            this.loader = loader;
            this.fallback = fallback;
            ClassHierarchyResolver parsing = ClassHierarchyResolver.ofResourceParsing(desc -> {
                String path = desc.descriptorString();
                return stream(path.substring(1, path.length() - 1));
            });
            this.classFile = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                    ClassHierarchyResolver.defaultResolver().orElse(parsing).cached(java.util.concurrent.ConcurrentHashMap::new)));
        }

        java.io.InputStream stream(String internal) {
            String path = internal + ".class";
            java.io.InputStream in = loader.getResourceAsStream(path);
            if (in == null && fallback != null) {
                in = fallback.getResourceAsStream(path);
            }
            return in != null ? in : ClassLoader.getSystemResourceAsStream(path);
        }

        Info info(String internal) {
            Info known = infos.get(internal);
            if (known != null) {
                return known;
            }
            Info made = MISSING;
            try (java.io.InputStream in = stream(internal)) {
                if (in != null) {
                    ClassModel m = ClassFile.of().parse(in.readAllBytes());
                    Map<String, Integer> methods = new java.util.HashMap<>();
                    for (MethodModel mm : m.methods()) {
                        methods.put(mm.methodName().stringValue() + mm.methodType().stringValue(), mm.flags().flagsMask());
                    }
                    Map<String, Integer> fields = new java.util.HashMap<>();
                    for (var f : m.fields()) {
                        fields.put(f.fieldName().stringValue() + ":" + f.fieldType().stringValue(), f.flags().flagsMask());
                    }
                    made = new Info(m.superclass().map(x -> x.asInternalName()).orElse(null), methods, fields);
                }
            } catch (java.io.IOException e) {
                made = MISSING;
            }
            infos.put(internal, made);
            return made;
        }

        Declared method(String owner, String name, String desc) {
            String key = name + desc;
            for (String c = owner; c != null; ) {
                Info i = info(c);
                if (i == MISSING) {
                    return null;
                }
                Integer f = i.methods().get(key);
                if (f != null) {
                    return new Declared(f, c);
                }
                c = i.superName();
            }
            return null;
        }

        Declared field(String owner, String name, String desc) {
            String key = name + ":" + desc;
            for (String c = owner; c != null; ) {
                Info i = info(c);
                if (i == MISSING) {
                    return null;
                }
                Integer f = i.fields().get(key);
                if (f != null) {
                    return new Declared(f, c);
                }
                c = i.superName();
            }
            return null;
        }
    }

    static String packageOf(String internal) {
        int i = internal.lastIndexOf('/');
        return i < 0 ? "" : internal.substring(0, i);
    }

    static String accessorName(Accessor a) {
        return "vellum$acc$" + a.op().name().toLowerCase() + "$" + Integer.toHexString((a.owner() + "." + a.name() + a.desc()).hashCode());
    }

    static MethodTypeDesc accessorType(ClassDesc self, Accessor a) {
        ClassDesc owner = ClassDesc.ofInternalName(a.owner());
        return switch (a.op()) {
            case GETFIELD -> MethodTypeDesc.of(ClassDesc.ofDescriptor(a.desc()), self);
            case PUTFIELD -> MethodTypeDesc.of(ConstantDescs.CD_void, self, ClassDesc.ofDescriptor(a.desc()));
            case GETSTATIC -> MethodTypeDesc.of(ClassDesc.ofDescriptor(a.desc()));
            case PUTSTATIC -> MethodTypeDesc.of(ConstantDescs.CD_void, ClassDesc.ofDescriptor(a.desc()));
            case INVOKESTATIC -> MethodTypeDesc.ofDescriptor(a.desc());
            default -> MethodTypeDesc.ofDescriptor(a.desc()).insertParameterTypes(0, self);
        };
    }

    static final class Plan {
        final Map<String, SuperCall> supers = new LinkedHashMap<>();
        final Map<String, Accessor> accessors = new LinkedHashMap<>();
        final Map<String, Accessor> bySig = new java.util.HashMap<>();
    }

    static String sig(Accessor a) {
        return a.op() + " " + a.owner() + "." + a.name() + a.desc();
    }

    static String sigOf(java.lang.classfile.CodeElement e) {
        if (e instanceof FieldInstruction f) {
            return f.opcode() + " " + f.owner().asInternalName() + "." + f.name().stringValue() + f.type().stringValue();
        }
        if (e instanceof InvokeInstruction i && (i.opcode() == Opcode.INVOKEVIRTUAL || i.opcode() == Opcode.INVOKESTATIC)) {
            return i.opcode() + " " + i.owner().asInternalName() + "." + i.name().stringValue() + i.type().stringValue();
        }
        return null;
    }

    static Accessor accessorFor(ClassModel cm, String selfName, Hierarchy h, java.lang.classfile.CodeElement e) {
        Opcode op;
        String owner;
        String name;
        String desc;
        boolean field;
        if (e instanceof FieldInstruction f) {
            op = f.opcode();
            owner = f.owner().asInternalName();
            name = f.name().stringValue();
            desc = f.type().stringValue();
            field = true;
        } else if (e instanceof InvokeInstruction i && (i.opcode() == Opcode.INVOKEVIRTUAL || i.opcode() == Opcode.INVOKESTATIC)) {
            op = i.opcode();
            owner = i.owner().asInternalName();
            name = i.name().stringValue();
            desc = i.type().stringValue();
            field = false;
        } else {
            return null;
        }
        if (owner.startsWith("[")) {
            return null;
        }
        Declared d = field ? h.field(owner, name, desc) : h.method(owner, name, desc);
        if (d == null || (d.flags() & ClassFile.ACC_PROTECTED) == 0 || packageOf(d.owner()).equals(packageOf(selfName))) {
            return null;
        }
        return new Accessor(op, owner, name, desc);
    }

    static Plan plan(ClassModel cm, Hierarchy h) {
        Plan plan = new Plan();
        java.util.Set<String> seen = new java.util.HashSet<>();
        ClassDesc self = cm.thisClass().asSymbol();
        String selfName = cm.thisClass().asInternalName();
        for (MethodModel m : cm.methods()) {
            if (!swappable(cm, m)) {
                continue;
            }
            for (var e : m.code().orElseThrow()) {
                if (e instanceof InvokeInstruction i && i.opcode() == Opcode.INVOKESPECIAL && !i.name().equalsString("<init>")
                        && !i.owner().asSymbol().equals(self)) {
                    String owner = i.owner().asInternalName();
                    plan.supers.putIfAbsent(bridgeName(owner, i.name().stringValue(), i.type().stringValue()),
                            new SuperCall(owner, i.name().stringValue(), i.type().stringValue(), i.isInterface()));
                } else {
                    String sg = sigOf(e);
                    if (sg != null && !seen.contains(sg)) {
                        seen.add(sg);
                        Accessor a = accessorFor(cm, selfName, h, e);
                        if (a != null) {
                            plan.accessors.putIfAbsent(accessorName(a), a);
                            plan.bySig.put(sg, a);
                        }
                    }
                }
            }
        }
        return plan;
    }

    public static byte[] shell(byte[] bytes, Hierarchy h) {
        ClassFile cf = h.classFile;
        ClassModel cm = cf.parse(bytes);
        if (!shellable(cm)) {
            return null;
        }
        ClassDesc self = cm.thisClass().asSymbol();
        Plan plan = plan(cm, h);
        DirectMethodHandleDesc bootstrap = MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC, LINKER, "bootstrap",
                MethodTypeDesc.of(ClassDesc.of("java.lang.invoke.CallSite"), ClassDesc.of("java.lang.invoke.MethodHandles$Lookup"),
                        ConstantDescs.CD_String, ClassDesc.of("java.lang.invoke.MethodType"), ConstantDescs.CD_String));
        ClassTransform methods = (cb, ce) -> {
            if (ce instanceof MethodModel m && swappable(cm, m)) {
                MethodTypeDesc type = implType(self, m);
                String key = key(m.methodName().stringValue(), m.methodType().stringValue());
                MethodTransform body = (mb, me) -> {
                    if (me instanceof CodeModel) {
                        mb.withCode(c -> {
                            int slot = 0;
                            for (int p = 0; p < type.parameterCount(); p++) {
                                TypeKind k = TypeKind.from(type.parameterType(p));
                                c.loadLocal(k, slot);
                                slot += k.slotSize();
                            }
                            c.invokedynamic(DynamicCallSiteDesc.of(bootstrap, implName(m), type, key));
                            c.return_(TypeKind.from(type.returnType()));
                        });
                    } else {
                        mb.with(me);
                    }
                };
                cb.transformMethod(m, body);
            } else {
                cb.with(ce);
            }
        };
        return cf.transformClass(cm, methods.andThen(ClassTransform.endHandler(cb -> {
            for (var e : plan.supers.entrySet()) {
                SuperCall s = e.getValue();
                MethodTypeDesc target = MethodTypeDesc.ofDescriptor(s.desc());
                MethodTypeDesc type = target.insertParameterTypes(0, self);
                cb.withMethodBody(e.getKey(), type, ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC | ClassFile.ACC_SYNTHETIC, c -> {
                    loadAll(c, type);
                    c.invokespecial(ClassDesc.ofInternalName(s.owner()), s.name(), target, s.isInterface());
                    c.return_(TypeKind.from(target.returnType()));
                });
            }
            for (var e : plan.accessors.entrySet()) {
                Accessor a = e.getValue();
                MethodTypeDesc type = accessorType(self, a);
                ClassDesc owner = ClassDesc.ofInternalName(a.owner());
                cb.withMethodBody(e.getKey(), type, ClassFile.ACC_PRIVATE | ClassFile.ACC_STATIC | ClassFile.ACC_SYNTHETIC, c -> {
                    loadAll(c, type);
                    switch (a.op()) {
                        case GETFIELD -> c.getfield(owner, a.name(), ClassDesc.ofDescriptor(a.desc()));
                        case PUTFIELD -> c.putfield(owner, a.name(), ClassDesc.ofDescriptor(a.desc()));
                        case GETSTATIC -> c.getstatic(owner, a.name(), ClassDesc.ofDescriptor(a.desc()));
                        case PUTSTATIC -> c.putstatic(owner, a.name(), ClassDesc.ofDescriptor(a.desc()));
                        case INVOKESTATIC -> c.invokestatic(owner, a.name(), MethodTypeDesc.ofDescriptor(a.desc()));
                        default -> c.invokevirtual(owner, a.name(), MethodTypeDesc.ofDescriptor(a.desc()));
                    }
                    c.return_(TypeKind.from(type.returnType()));
                });
            }
        })));
    }

    static void loadAll(java.lang.classfile.CodeBuilder c, MethodTypeDesc type) {
        int slot = 0;
        for (int p = 0; p < type.parameterCount(); p++) {
            TypeKind k = TypeKind.from(type.parameterType(p));
            c.loadLocal(k, slot);
            slot += k.slotSize();
        }
    }

    public static Set<String> bridges(byte[] bytes, Hierarchy h) {
        Plan p = plan(h.classFile.parse(bytes), h);
        Set<String> out = new java.util.TreeSet<>(p.supers.keySet());
        out.addAll(p.accessors.keySet());
        return out;
    }

    public static byte[] impl(byte[] bytes, Hierarchy h, String implInternalName, Set<String> keys) {
        ClassModel cm = h.classFile.parse(bytes);
        return impl(cm, h, plan(cm, h), implInternalName, keys);
    }

    static byte[] impl(ClassModel cm, Hierarchy h, Plan plan, String implInternalName, Set<String> keys) {
        ClassFile cf = h.classFile;
        ClassDesc self = cm.thisClass().asSymbol();
        CodeTransform fix = (cb, ce) -> {
            if (ce instanceof InvokeInstruction i && i.opcode() == Opcode.INVOKESPECIAL && !i.name().equalsString("<init>")) {
                if (i.owner().asSymbol().equals(self)) {
                    cb.invokevirtual(self, i.name().stringValue(), i.typeSymbol());
                } else {
                    String owner = i.owner().asInternalName();
                    String name = i.name().stringValue();
                    cb.invokestatic(self, bridgeName(owner, name, i.type().stringValue()), i.typeSymbol().insertParameterTypes(0, self));
                }
                return;
            }
            String sg = sigOf(ce);
            Accessor a = sg == null ? null : plan.bySig.get(sg);
            if (a != null) {
                cb.invokestatic(self, accessorName(a), accessorType(self, a));
            } else {
                cb.with(ce);
            }
        };
        return cf.build(ClassDesc.ofInternalName(implInternalName), cb -> {
            cb.withFlags(ClassFile.ACC_FINAL | ClassFile.ACC_SYNTHETIC | ClassFile.ACC_SUPER);
            cb.withVersion(cm.majorVersion(), cm.minorVersion());
            for (MethodModel m : cm.methods()) {
                if (!swappable(cm, m)) {
                    continue;
                }
                String k = key(m.methodName().stringValue(), m.methodType().stringValue());
                if (keys != null && !keys.contains(k)) {
                    continue;
                }
                MethodTransform only = (b2, me) -> {
                    if (me instanceof CodeModel code) {
                        b2.transformCode(code, fix);
                    }
                };
                cb.withMethod(implName(m), implType(self, m), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_SYNTHETIC,
                        mb -> mb.transform(m, only));
            }
        });
    }

    public static Map<String, String> fingerprints(byte[] bytes, Hierarchy h) {
        ClassModel cm = h.classFile.parse(bytes);
        Plan plan = plan(cm, h);
        Map<String, String> out = new TreeMap<>();
        for (MethodModel m : cm.methods()) {
            if (swappable(cm, m)) {
                String k = key(m.methodName().stringValue(), m.methodType().stringValue());
                out.put(k, digest(impl(cm, h, plan, "vellum/Fingerprint", Set.of(k))));
            }
        }
        return out;
    }

    public static String structure(byte[] bytes) {
        ClassModel cm = ClassFile.of().parse(bytes);
        StringBuilder sb = new StringBuilder();
        sb.append(cm.flags().flagsMask()).append(' ').append(cm.superclass().map(s -> s.asInternalName()).orElse("")).append('\n');
        List<String> parts = new ArrayList<>();
        cm.interfaces().forEach(i -> parts.add("i " + i.asInternalName()));
        cm.fields().forEach(f -> parts.add("f " + f.fieldName().stringValue() + f.fieldType().stringValue() + " " + f.flags().flagsMask()));
        cm.methods().forEach(m -> parts.add("m " + m.methodName().stringValue() + m.methodType().stringValue() + " " + m.flags().flagsMask()
                + (m.code().isPresent() ? "" : " nocode")));
        java.util.Collections.sort(parts);
        for (String p : parts) {
            sb.append(p).append('\n');
        }
        return sb.toString();
    }

    static String digest(byte[] s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s);
            return java.util.HexFormat.of().formatHex(d);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
