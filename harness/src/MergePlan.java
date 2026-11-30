import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class MergePlan {
    static final int PUBLIC = AccessFlag.PUBLIC.mask();
    static final int PRIVATE = AccessFlag.PRIVATE.mask();
    static final int PROTECTED = AccessFlag.PROTECTED.mask();
    static final int STATIC = AccessFlag.STATIC.mask();
    static final int FINAL = AccessFlag.FINAL.mask();
    static final int ABSTRACT = AccessFlag.ABSTRACT.mask();
    static final int NATIVE = AccessFlag.NATIVE.mask();
    static final int SYNTHETIC = AccessFlag.SYNTHETIC.mask();
    static final int BRIDGE = AccessFlag.BRIDGE.mask();

    record Iface(ClassDesc type, String prefix, boolean unique) {
    }

    record Replace(Unit unit, MethodModel source, int flags) {
    }

    record MethodAdd(Unit unit, MethodModel source, String name, MethodTypeDesc type, int flags, Consumer<CodeBuilder> body) {
        boolean generated() {
            return body != null;
        }
    }

    record FieldAdd(Unit unit, FieldModel source, String name, ClassDesc type, int flags) {
    }

    static final class Unit {
        final MixinSpec.MixinInfo mixin;
        final boolean isInterface;
        final MergeMap map;
        final List<Iface> ifaces = new ArrayList<>();
        MethodModel ctor;
        MethodModel clinit;

        Unit(MixinSpec.MixinInfo mixin, MergePlan plan) {
            this.mixin = mixin;
            this.isInterface = mixin.model.flags().has(AccessFlag.INTERFACE);
            ClassDesc mixinSuper = mixin.model.superclass().map(ClassEntry::asSymbol).orElse(null);
            ClassDesc targetSuper = plan.targetInterface ? null : plan.target.superclass().map(ClassEntry::asSymbol).orElse(null);
            this.map = new MergeMap(mixin.desc, plan.targetDesc, mixinSuper, targetSuper, plan.targetInterface);
            this.map.inner = new MergeInner.Relocator(mixin, plan.targetDesc, plan.ctx.loader);
            this.map.inner.map = this.map;
        }
    }

    final WeaveContext ctx;
    final ClassModel target;
    final ClassDesc targetDesc;
    final boolean targetInterface;
    final boolean targetAbstract;
    final MergeHierarchy hierarchy;
    final List<Unit> units = new ArrayList<>();
    final Map<String, MethodModel> targetMethods = new HashMap<>();
    final Set<String> usedFields = new HashSet<>();
    final Map<String, Replace> replaced = new HashMap<>();
    final Map<String, String> displaced = new HashMap<>();
    final Set<String> mutableFields = new HashSet<>();
    final Map<String, MethodAdd> methodAdds = new LinkedHashMap<>();
    final List<FieldAdd> fieldAdds = new ArrayList<>();
    final Set<ClassDesc> interfaces = new LinkedHashSet<>();
    final List<Unit> ctorInits = new ArrayList<>();
    final List<Unit> clinits = new ArrayList<>();
    java.lang.classfile.attribute.NestMembersAttribute nestMembers;

    private MergePlan(WeaveContext ctx) {
        this.ctx = ctx;
        this.target = ctx.target;
        this.targetDesc = ctx.targetDesc;
        this.targetInterface = target.flags().has(AccessFlag.INTERFACE);
        this.targetAbstract = target.flags().has(AccessFlag.ABSTRACT);
        this.hierarchy = new MergeHierarchy(ctx.loader);
        for (MethodModel m : target.methods()) {
            targetMethods.put(m.methodName().stringValue() + m.methodType().stringValue(), m);
        }
        for (FieldModel f : target.fields()) {
            usedFields.add(MergeMap.fieldKey(f.fieldName().stringValue(), f.fieldTypeSymbol()));
        }
    }

    static MergePlan build(WeaveContext ctx) {
        MergePlan plan = new MergePlan(ctx);
        for (MixinSpec.MixinInfo mixin : ctx.mixins) {
            Unit u = new Unit(mixin, plan);
            plan.units.add(u);
            plan.planUnit(u);
        }
        return plan;
    }

    MixinSpec.MixinError error(Unit u, String member, String message) {
        return new MixinSpec.MixinError("[" + u.mixin.modId + "] " + u.mixin.simpleName() + (member.isEmpty() ? "" : "#" + member)
                + " -> " + MixinSpec.className(targetDesc) + ": " + message);
    }

    private boolean methodUsed(String key) {
        return targetMethods.containsKey(key) || methodAdds.containsKey(key);
    }

    private void planUnit(Unit u) {
        ClassModel mm = u.mixin.model;
        if (targetInterface && !u.isInterface) {
            throw error(u, "", "a class mixin cannot be merged into an interface target");
        }
        collectInterfaces(u);
        for (FieldModel f : mm.fields()) {
            if (MixinSpec.find(f, MixinSpec.SHADOW) != null) {
                shadowField(u, f);
            }
        }
        for (MethodModel m : mm.methods()) {
            if (MixinSpec.find(m, MixinSpec.SHADOW) != null) {
                shadowMethod(u, m);
            }
        }
        for (FieldModel f : mm.fields()) {
            if (MixinSpec.find(f, MixinSpec.SHADOW) == null) {
                addField(u, f);
            }
        }
        pickInitializers(u);
        for (MethodModel m : mm.methods()) {
            String name = m.methodName().stringValue();
            if (name.equals("<init>") || name.equals("<clinit>") || MixinSpec.find(m, MixinSpec.SHADOW) != null) {
                continue;
            }
            addMethod(u, m);
        }
    }

    private void collectInterfaces(Unit u) {
        ClassModel mm = u.mixin.model;
        if (u.isInterface) {
            boolean extendsTarget = false;
            for (ClassEntry e : mm.interfaces()) {
                interfaces.add(e.asSymbol());
                extendsTarget |= e.asSymbol().equals(targetDesc);
            }
            if (!extendsTarget) {
                interfaces.add(u.mixin.desc);
            }
        } else {
            for (ClassEntry e : mm.interfaces()) {
                interfaces.add(e.asSymbol());
            }
        }
        Annotation impl = MixinSpec.find(mm, MixinSpec.IMPLEMENTS);
        if (impl == null) {
            return;
        }
        for (AnnotationValue v : MixinSpec.list(MixinSpec.element(impl, "value"))) {
            if (!(v instanceof AnnotationValue.OfAnnotation oa)) {
                continue;
            }
            Annotation a = oa.annotation();
            if (!(MixinSpec.element(a, "iface") instanceof AnnotationValue.OfClass c)) {
                continue;
            }
            Iface iface = new Iface(c.classSymbol(), MixinSpec.string(MixinSpec.element(a, "prefix"), ""),
                    MixinSpec.bool(MixinSpec.element(a, "unique"), false));
            u.ifaces.add(iface);
            interfaces.add(iface.type());
        }
    }

    private List<String> shadowNames(Annotation shadow, String name) {
        String prefix = MixinSpec.string(MixinSpec.element(shadow, "prefix"), "shadow$");
        List<String> candidates = new ArrayList<>();
        if (!prefix.isEmpty() && name.startsWith(prefix) && name.length() > prefix.length()) {
            candidates.add(name.substring(prefix.length()));
        }
        candidates.add(name);
        candidates.addAll(MixinSpec.strings(MixinSpec.element(shadow, "aliases")));
        return candidates;
    }

    private void shadowField(Unit u, FieldModel f) {
        String name = f.fieldName().stringValue();
        ClassDesc origType = f.fieldTypeSymbol();
        ClassDesc type = u.map.cls(origType);
        List<String> candidates = shadowNames(MixinSpec.find(f, MixinSpec.SHADOW), name);
        String found = null;
        for (String c : candidates) {
            if (usedFields.contains(MergeMap.fieldKey(c, type))) {
                found = c;
                break;
            }
        }
        if (found == null) {
            for (String c : candidates) {
                MergeHierarchy.Found r = hierarchy.field(target, false, c, type.descriptorString());
                if (r != MergeHierarchy.Found.NO) {
                    found = c;
                    break;
                }
            }
        }
        if (found == null) {
            throw error(u, name, "@Shadow field " + candidates + " of type " + type.displayName() + " not found in the target");
        }
        u.map.fields.put(MergeMap.fieldKey(name, origType), found);
        if (MixinSpec.find(f, MixinSpec.MUTABLE) != null) {
            mutableFields.add(MergeMap.fieldKey(found, type));
        }
    }

    private void shadowMethod(Unit u, MethodModel m) {
        String name = m.methodName().stringValue();
        MethodTypeDesc origType = m.methodTypeSymbol();
        MethodTypeDesc type = u.map.type(origType);
        List<String> candidates = shadowNames(MixinSpec.find(m, MixinSpec.SHADOW), name);
        String found = null;
        for (String c : candidates) {
            if (targetMethods.containsKey(MergeMap.methodKey(c, type))) {
                found = c;
                break;
            }
        }
        if (found == null) {
            for (String c : candidates) {
                MergeHierarchy.Found r = hierarchy.method(target, false, c, type.descriptorString());
                if (r != MergeHierarchy.Found.NO) {
                    found = c;
                    break;
                }
            }
        }
        if (found == null) {
            throw error(u, name, "@Shadow method " + candidates + type.displayDescriptor() + " not found in the target");
        }
        u.map.methods.put(MergeMap.methodKey(name, origType), found);
    }

    private String uniqueFieldName(Unit u, String base, ClassDesc type) {
        for (int n = 0;; n++) {
            String candidate = base + "$" + u.mixin.simpleName() + "$" + n;
            if (!usedFields.contains(MergeMap.fieldKey(candidate, type))) {
                return candidate;
            }
        }
    }

    private String uniqueMethodName(Unit u, String base, MethodTypeDesc type) {
        for (int n = 0;; n++) {
            String candidate = base + "$" + u.mixin.simpleName() + "$" + n;
            if (!methodUsed(MergeMap.methodKey(candidate, type))) {
                return candidate;
            }
        }
    }

    private void addField(Unit u, FieldModel f) {
        String name = f.fieldName().stringValue();
        ClassDesc origType = f.fieldTypeSymbol();
        ClassDesc type = u.map.cls(origType);
        int flags = f.flags().flagsMask();
        String newName = name;
        if (usedFields.contains(MergeMap.fieldKey(name, type))) {
            Annotation unique = MixinSpec.find(f, MixinSpec.UNIQUE);
            if (unique == null && (flags & SYNTHETIC) == 0) {
                return;
            }
            newName = uniqueFieldName(u, name, type);
            u.map.fields.put(MergeMap.fieldKey(name, origType), newName);
            warnUnique(u, unique, name, newName, flags);
        }
        usedFields.add(MergeMap.fieldKey(newName, type));
        fieldAdds.add(new FieldAdd(u, f, newName, type, flags));
    }

    private void warnUnique(Unit u, Annotation unique, String name, String newName, int flags) {
        boolean silent = unique != null && MixinSpec.bool(MixinSpec.element(unique, "silent"), false);
        boolean visible = (flags & PRIVATE) == 0 && (flags & SYNTHETIC) == 0;
        if (!silent && visible && ctx.log != null) {
            ctx.log.println("  mixin: @Unique " + u.mixin.simpleName() + "#" + name + " conflicts in "
                    + MixinSpec.className(targetDesc) + ", renamed to " + newName);
        }
    }

    private void pickInitializers(Unit u) {
        for (MethodModel m : u.mixin.model.methods()) {
            if (m.code().isEmpty()) {
                continue;
            }
            if (m.methodName().equalsString("<clinit>")) {
                u.clinit = m;
            } else if (m.methodName().equalsString("<init>") && (u.ctor == null || m.methodTypeSymbol().parameterCount() == 0)) {
                u.ctor = m;
            }
        }
        if (u.ctor != null && MergeCode.hasInitializer(u.ctor.code().get(), true)) {
            ctorInits.add(u);
        }
        if (u.clinit != null && MergeCode.hasInitializer(u.clinit.code().get(), false)) {
            clinits.add(u);
        }
    }

    private static int visibility(int flags) {
        if ((flags & PUBLIC) != 0) {
            return 3;
        }
        if ((flags & PROTECTED) != 0) {
            return 2;
        }
        return (flags & PRIVATE) != 0 ? 0 : 1;
    }

    private void addMethod(Unit u, MethodModel m) {
        String name = m.methodName().stringValue();
        MethodTypeDesc origType = m.methodTypeSymbol();
        String origKey = MergeMap.methodKey(name, origType);
        int flags = m.flags().flagsMask();
        boolean isStatic = (flags & STATIC) != 0;

        String handlerName = u.mixin.handlerNames.get(origKey);
        if (handlerName != null) {
            int handlerFlags = PRIVATE | SYNTHETIC | (isStatic ? STATIC : 0);
            u.map.methods.put(origKey, handlerName);
            u.map.rawMethods.add(origKey);
            methodAdds.put(MergeMap.methodKey(handlerName, origType), new MethodAdd(u, m, handlerName, origType, handlerFlags, null));
            return;
        }

        Annotation accessor = MixinSpec.find(m, MixinSpec.ACCESSOR);
        Annotation invoker = MixinSpec.find(m, MixinSpec.INVOKER);
        if (accessor != null || invoker != null) {
            addGenerated(u, m, accessor != null ? accessor : invoker, invoker != null);
            return;
        }

        MethodTypeDesc type = u.map.type(origType);
        Annotation overwrite = MixinSpec.find(m, MixinSpec.OVERWRITE);
        if (overwrite != null) {
            addOverwrite(u, m, overwrite, origKey, type, flags);
            return;
        }

        if ((flags & ABSTRACT) != 0) {
            if ((targetInterface || targetAbstract) && !methodUsed(MergeMap.methodKey(name, type))) {
                methodAdds.put(MergeMap.methodKey(name, type), new MethodAdd(u, m, name, type, flags, null));
            }
            return;
        }

        String newName = name;
        boolean softUnique = false;
        for (Iface i : u.ifaces) {
            if (!i.prefix().isEmpty() && name.startsWith(i.prefix()) && name.length() > i.prefix().length()) {
                newName = name.substring(i.prefix().length());
                if (hierarchy.methodNamed(MixinSpec.className(i.type()), newName) == MergeHierarchy.Found.NO) {
                    throw error(u, name, "interface " + i.type().displayName() + " has no method named " + newName);
                }
                flags = (flags & ~(PRIVATE | PROTECTED)) | PUBLIC;
                softUnique = i.unique();
                u.map.methods.put(origKey, newName);
                break;
            }
        }
        String key = MergeMap.methodKey(newName, type);
        Annotation unique = MixinSpec.find(m, MixinSpec.UNIQUE);
        Annotation intrinsic = MixinSpec.find(m, MixinSpec.INTRINSIC);
        if (methodUsed(key)) {
            boolean synthetic = (flags & SYNTHETIC) != 0 && (flags & BRIDGE) == 0;
            if (intrinsic != null) {
                addIntrinsic(u, m, intrinsic, origKey, newName, key, flags);
                return;
            }
            if (!newName.equals(name) && (softUnique || unique != null)) {
                return;
            }
            MethodModel existing = targetMethods.get(key);
            if (unique == null && !synthetic && existing != null && m.code().isPresent() && !replaced.containsKey(key)
                    && ((existing.flags().flagsMask() ^ flags) & STATIC) == 0) {
                replaced.put(key, new Replace(u, m, flags & ~(ABSTRACT | NATIVE)));
                u.map.methods.put(origKey, newName);
                return;
            }
            if (unique == null && !synthetic) {
                throw error(u, name, "method already exists in the target; mark it @Unique, @Intrinsic or @Overwrite");
            }
            String renamed = uniqueMethodName(u, newName, type);
            u.map.methods.put(origKey, renamed);
            warnUnique(u, unique, name, renamed, flags);
            newName = renamed;
            key = MergeMap.methodKey(newName, type);
        } else if (!newName.equals(name)) {
            u.map.methods.put(origKey, newName);
        }
        methodAdds.put(key, new MethodAdd(u, m, newName, type, flags, null));
    }

    private void addGenerated(Unit u, MethodModel m, Annotation ann, boolean invoker) {
        String name = m.methodName().stringValue();
        MergeAccessor.Result r = MergeAccessor.generate(this, u, m, ann, invoker);
        String key = MergeMap.methodKey(name, r.type());
        MethodAdd existing = methodAdds.get(key);
        if (existing != null && existing.generated()) {
            return;
        }
        if (targetMethods.containsKey(key)) {
            return;
        }
        if (methodUsed(key)) {
            throw error(u, name, "generated accessor conflicts with an existing method in the target");
        }
        if (r.mutableField() != null) {
            mutableFields.add(r.mutableField());
        }
        methodAdds.put(key, new MethodAdd(u, m, name, r.type(), r.flags(), r.body()));
    }

    private void addOverwrite(Unit u, MethodModel m, Annotation overwrite, String origKey, MethodTypeDesc type, int flags) {
        String name = m.methodName().stringValue();
        if (m.code().isEmpty()) {
            throw error(u, name, "@Overwrite method has no body");
        }
        List<String> candidates = new ArrayList<>();
        candidates.add(name);
        candidates.addAll(MixinSpec.strings(MixinSpec.element(overwrite, "aliases")));
        for (String c : candidates) {
            String key = MergeMap.methodKey(c, type);
            MethodModel existing = targetMethods.get(key);
            if (existing != null) {
                int targetFlags = existing.flags().flagsMask();
                if (((targetFlags ^ flags) & STATIC) != 0) {
                    throw error(u, name, "@Overwrite static mismatch with target method " + c);
                }
                if (visibility(flags) < visibility(targetFlags)) {
                    throw error(u, name, "@Overwrite reduces the visibility of target method " + c);
                }
                replaced.put(key, new Replace(u, m, flags & ~(ABSTRACT | NATIVE)));
                u.map.methods.put(origKey, c);
                return;
            }
        }
        throw error(u, name, "@Overwrite target method " + candidates + type.displayDescriptor() + " not found");
    }

    private void addIntrinsic(Unit u, MethodModel m, Annotation intrinsic, String origKey, String newName, String key, int flags) {
        MethodModel existing = targetMethods.get(key);
        MethodTypeDesc type = u.map.type(m.methodTypeSymbol());
        u.map.methods.put(origKey, newName);
        if (existing == null) {
            methodAdds.put(key, new MethodAdd(u, m, newName, type, flags, null));
            return;
        }
        if (((existing.flags().flagsMask() ^ flags) & STATIC) != 0) {
            throw error(u, m.methodName().stringValue(), "@Intrinsic static mismatch with target method " + newName);
        }
        if (!MixinSpec.bool(MixinSpec.element(intrinsic, "displace"), false)) {
            return;
        }
        replaced.put(key, new Replace(u, m, flags & ~(ABSTRACT | NATIVE)));
        displaced.put(key, "displaced$" + newName);
    }
}
