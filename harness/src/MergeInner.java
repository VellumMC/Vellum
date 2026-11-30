import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Interfaces;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Superclass;
import java.lang.classfile.attribute.EnclosingMethodAttribute;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.attribute.PermittedSubclassesAttribute;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MergeInner {
    private MergeInner() {
    }

    private static final Map<String, byte[]> GENERATED = new ConcurrentHashMap<>();
    private static final Map<String, String> OWNERS = new ConcurrentHashMap<>();
    private static final Map<ClassDesc, ClassHierarchyResolver.ClassHierarchyInfo> HIERARCHY = new ConcurrentHashMap<>();

    static byte[] generated(String dottedName) {
        return GENERATED.get(dottedName);
    }

    static ClassHierarchyResolver hierarchy() {
        return HIERARCHY::get;
    }

    static List<String> generatedNames() {
        return new ArrayList<>(GENERATED.keySet());
    }

    private record Pending(ClassModel source, ClassDesc name) {
    }

    static final class Relocator {
        private final MixinSpec.MixinInfo mixin;
        private final ClassDesc target;
        private final ClassLoader loader;
        private final String prefix;
        private final Map<ClassDesc, ClassDesc> done = new HashMap<>();
        private final List<Pending> pending = new ArrayList<>();
        final List<ClassDesc> created = new ArrayList<>();
        MergeMap map;

        Relocator(MixinSpec.MixinInfo mixin, ClassDesc target, ClassLoader loader) {
            this.mixin = mixin;
            this.target = target;
            this.loader = loader;
            this.prefix = "L" + MixinSpec.className(mixin.desc) + "$";
        }

        ClassDesc relocate(ClassDesc d) {
            if (!d.descriptorString().startsWith(prefix)) {
                return d;
            }
            if (done.containsKey(d)) {
                return done.get(d);
            }
            ClassModel src = read(d);
            if (src == null) {
                done.put(d, d);
                return d;
            }
            ClassDesc name = ClassDesc.ofInternalName(freeName(d));
            done.put(d, name);
            created.add(name);
            pending.add(new Pending(src, name));
            boolean iface = src.flags().has(AccessFlag.INTERFACE);
            ClassDesc sup = src.superclass().map(e -> map.cls(e.asSymbol())).orElse(ClassDesc.of("java.lang.Object"));
            HIERARCHY.put(name, iface ? ClassHierarchyResolver.ClassHierarchyInfo.ofInterface()
                    : ClassHierarchyResolver.ClassHierarchyInfo.ofClass(sup));
            return name;
        }

        private ClassModel read(ClassDesc d) {
            String internal = MixinSpec.className(d);
            try (InputStream in = loader.getResourceAsStream(internal + ".class")) {
                return in == null ? null : ClassFile.of().parse(in.readAllBytes());
            } catch (IOException e) {
                return null;
            }
        }

        private String freeName(ClassDesc d) {
            String outer = MixinSpec.className(mixin.desc);
            String suffix = MixinSpec.className(d).substring(outer.length());
            String base = MixinSpec.className(target) + "$" + mixin.simpleName();
            String owner = mixin.modId + ":" + outer + ">" + MixinSpec.className(target);
            String plain = base + suffix;
            String known = OWNERS.putIfAbsent(plain, owner);
            if (known == null || known.equals(owner)) {
                return plain;
            }
            String hashed = base + "$" + Integer.toHexString(owner.hashCode()) + suffix;
            OWNERS.put(hashed, owner);
            return hashed;
        }

        boolean drain(ClassFile cf, ClassDesc nestHost) {
            boolean any = false;
            while (!pending.isEmpty()) {
                Pending p = pending.remove(pending.size() - 1);
                byte[] bytes = build(cf, p.source(), p.name(), nestHost);
                GENERATED.put(p.name().descriptorString().substring(1, p.name().descriptorString().length() - 1).replace('/', '.'), bytes);
                any = true;
            }
            return any;
        }

        private byte[] build(ClassFile cf, ClassModel src, ClassDesc name, ClassDesc nestHost) {
            java.lang.classfile.ClassTransform body = (cb, ce) -> {
                if (ce instanceof Superclass s) {
                    cb.withSuperclass(map.cls(s.superclassEntry().asSymbol()));
                } else if (ce instanceof Interfaces i) {
                    List<ClassDesc> out = new ArrayList<>();
                    for (ClassEntry e : i.interfaces()) {
                        out.add(map.cls(e.asSymbol()));
                    }
                    cb.withInterfaceSymbols(out);
                } else if (ce instanceof FieldModel f) {
                    cb.withField(f.fieldName().stringValue(), map.cls(f.fieldTypeSymbol()), fb -> {
                        fb.withFlags(f.flags().flagsMask());
                        MergeCode.copyFieldAttributes(f, fb);
                    });
                } else if (ce instanceof MethodModel m) {
                    cb.withMethod(m.methodName().stringValue(), map.type(m.methodTypeSymbol()), m.flags().flagsMask(), mb -> {
                        MergeCode.copyMethodAttributes(m, mb);
                        if (m.code().isPresent()) {
                            mb.withCode(c -> MergeCode.copy(m.code().get(), c, map));
                        }
                    });
                } else if (ce instanceof InnerClassesAttribute || ce instanceof EnclosingMethodAttribute || ce instanceof NestHostAttribute
                        || ce instanceof NestMembersAttribute || ce instanceof PermittedSubclassesAttribute || ce instanceof RecordAttribute) {
                    return;
                } else {
                    cb.with(ce);
                }
            };
            return cf.transformClass(src, name, body.andThen(java.lang.classfile.ClassTransform.endHandler(cb -> {
                if (nestHost != null) {
                    cb.with(NestHostAttribute.of(nestHost));
                }
            })));
        }
    }

    static void finish(MergePlan plan, java.lang.classfile.ClassBuilder cb) {
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hierarchy().orElse(
                ClassHierarchyResolver.defaultResolver().orElse(ClassHierarchyResolver.ofResourceParsing(plan.ctx.loader)))));
        boolean host = plan.target.findAttribute(Attributes.nestHost()).isEmpty();
        ClassDesc nestHost = host ? plan.targetDesc : null;
        List<ClassDesc> members = new ArrayList<>();
        if (plan.nestMembers != null) {
            for (ClassEntry e : plan.nestMembers.nestMembers()) {
                members.add(e.asSymbol());
            }
        }
        boolean progress = true;
        while (progress) {
            progress = false;
            for (MergePlan.Unit u : plan.units) {
                progress |= u.map.inner.drain(cf, nestHost);
            }
        }
        if (host) {
            for (MergePlan.Unit u : plan.units) {
                for (ClassDesc d : u.map.inner.created) {
                    if (!members.contains(d)) {
                        members.add(d);
                    }
                }
            }
        }
        if (!members.isEmpty()) {
            cb.with(NestMembersAttribute.ofSymbols(members));
        }
    }
}
