import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class MixinSpec {
    private MixinSpec() {
    }

    static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    static final String FINAL = "Lorg/spongepowered/asm/mixin/Final;";
    static final String MUTABLE = "Lorg/spongepowered/asm/mixin/Mutable;";
    static final String PSEUDO = "Lorg/spongepowered/asm/mixin/Pseudo;";
    static final String INTRINSIC = "Lorg/spongepowered/asm/mixin/Intrinsic;";
    static final String SOFT_OVERRIDE = "Lorg/spongepowered/asm/mixin/SoftOverride;";
    static final String IMPLEMENTS = "Lorg/spongepowered/asm/mixin/Implements;";
    static final String INTERFACE = "Lorg/spongepowered/asm/mixin/Interface;";
    static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    static final String MODIFY_ARG = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
    static final String MODIFY_ARGS = "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;";
    static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    static final String MODIFY_CONSTANT = "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;";
    static final String SURROGATE = "Lorg/spongepowered/asm/mixin/injection/Surrogate;";
    static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    static final String MODIFY_EXPRESSION_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
    static final String MODIFY_RETURN_VALUE = "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    static final String WRAP_WITH_CONDITION = "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;";
    static final String WRAP_WITH_CONDITION_V2 = "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;";
    static final String WRAP_METHOD = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";
    static final String MODIFY_RECEIVER = "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;";
    static final String EXPRESSIONS = "Lcom/llamalad7/mixinextras/expression/";

    static final Set<String> INJECTORS = Set.of(INJECT, REDIRECT, MODIFY_ARG, MODIFY_ARGS, MODIFY_VARIABLE, MODIFY_CONSTANT,
            WRAP_OPERATION, MODIFY_EXPRESSION_VALUE, MODIFY_RETURN_VALUE, WRAP_WITH_CONDITION, WRAP_WITH_CONDITION_V2, WRAP_METHOD,
            MODIFY_RECEIVER);

    record At(String id, String value, String target, int ordinal, String shift, int by, int opcode, List<String> args, String selector) {
        At(String id, String value, String target, int ordinal, String shift, int by, int opcode, List<String> args) {
            this(id, value, target, ordinal, shift, by, opcode, args, "");
        }

        At withOrdinal(int n) {
            return new At(id, value, target, n, shift, by, opcode, args, selector);
        }
    }

    record Slice(String id, At from, At to) {
    }

    record Handler(String annotation, MixinInfo mixin, MethodModel method, String newName, boolean isStatic, List<String> selectors,
                   List<At> ats, List<Slice> slices, Annotation raw) {
    }

    record TargetMethod(ClassDesc owner, MethodModel model, boolean isStatic, MethodTypeDesc type, String name, boolean ownerInterface) {
        TargetMethod(ClassDesc owner, MethodModel model, boolean isStatic, MethodTypeDesc type, String name) {
            this(owner, model, isStatic, type, name, false);
        }
    }

    static final class MixinInfo {
        final String modId;
        final byte[] bytes;
        final ClassModel model;
        final ClassDesc desc;
        final int priority;
        final boolean pseudo;
        final List<String> targets;
        final List<Handler> handlers = new ArrayList<>();
        final Map<String, String> handlerNames = new HashMap<>();
        int order;
        boolean required = true;
        int defaultRequire;
        org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin plugin;
        String name;
        org.spongepowered.asm.mixin.extensibility.IMixinConfig config;

        MixinInfo(String modId, byte[] bytes, ClassModel model, ClassDesc desc, int priority, boolean pseudo, List<String> targets) {
            this.modId = modId;
            this.bytes = bytes;
            this.model = model;
            this.desc = desc;
            this.priority = priority;
            this.pseudo = pseudo;
            this.targets = targets;
        }

        String simpleName() {
            return desc.displayName();
        }
    }

    static final class MixinError extends RuntimeException {
        MixinInfo mixin;

        MixinError(String message) {
            super(message);
        }
    }

    static List<Annotation> annotations(AttributedElement e) {
        List<Annotation> out = new ArrayList<>();
        e.findAttribute(Attributes.runtimeInvisibleAnnotations()).map(RuntimeInvisibleAnnotationsAttribute::annotations).ifPresent(out::addAll);
        e.findAttribute(Attributes.runtimeVisibleAnnotations()).map(RuntimeVisibleAnnotationsAttribute::annotations).ifPresent(out::addAll);
        return out;
    }

    static Annotation find(AttributedElement e, String descriptor) {
        for (Annotation a : annotations(e)) {
            if (a.className().equalsString(descriptor)) {
                return a;
            }
        }
        return null;
    }

    static AnnotationValue element(Annotation a, String name) {
        for (AnnotationElement el : a.elements()) {
            if (el.name().equalsString(name)) {
                return el.value();
            }
        }
        return null;
    }

    static List<AnnotationValue> list(AnnotationValue v) {
        if (v == null) {
            return List.of();
        }
        if (v instanceof AnnotationValue.OfArray arr) {
            return arr.values();
        }
        return List.of(v);
    }

    static List<String> strings(AnnotationValue v) {
        List<String> out = new ArrayList<>();
        for (AnnotationValue x : list(v)) {
            if (x instanceof AnnotationValue.OfString s) {
                out.add(s.stringValue());
            }
        }
        return out;
    }

    static String string(AnnotationValue v, String dflt) {
        return v instanceof AnnotationValue.OfString s ? s.stringValue() : dflt;
    }

    static int integer(AnnotationValue v, int dflt) {
        return v instanceof AnnotationValue.OfInt i ? i.intValue() : dflt;
    }

    static boolean bool(AnnotationValue v, boolean dflt) {
        return v instanceof AnnotationValue.OfBoolean b ? b.booleanValue() : dflt;
    }

    static String enumName(AnnotationValue v, String dflt) {
        return v instanceof AnnotationValue.OfEnum e ? e.constantName().stringValue() : dflt;
    }

    static At parseAt(Annotation a) {
        String value = string(element(a, "value"), "").trim().toUpperCase(java.util.Locale.ROOT);
        String selector = "";
        int colon = value.lastIndexOf(':');
        if (colon > 0 && Set.of("FIRST", "LAST", "ONE").contains(value.substring(colon + 1))) {
            selector = value.substring(colon + 1);
            value = value.substring(0, colon);
        }
        return new At(string(element(a, "id"), ""), value, string(element(a, "target"), ""),
                integer(element(a, "ordinal"), -1), enumName(element(a, "shift"), "NONE"), integer(element(a, "by"), 0),
                integer(element(a, "opcode"), -1), strings(element(a, "args")), selector);
    }

    static List<At> parseAts(AnnotationValue v) {
        List<At> out = new ArrayList<>();
        for (AnnotationValue x : list(v)) {
            if (x instanceof AnnotationValue.OfAnnotation oa) {
                out.add(parseAt(oa.annotation()));
            }
        }
        return out;
    }

    static List<Slice> parseSlices(AnnotationValue v) {
        List<Slice> out = new ArrayList<>();
        for (AnnotationValue x : list(v)) {
            if (x instanceof AnnotationValue.OfAnnotation oa) {
                Annotation s = oa.annotation();
                List<At> from = parseAts(element(s, "from"));
                List<At> to = parseAts(element(s, "to"));
                out.add(new Slice(string(element(s, "id"), ""), from.isEmpty() ? null : from.get(0), to.isEmpty() ? null : to.get(0)));
            }
        }
        return out;
    }

    static String className(ClassDesc d) {
        return d.packageName().isEmpty() ? d.displayName() : d.packageName().replace('.', '/') + "/" + d.displayName();
    }

    static MixinInfo parse(String modId, byte[] bytes) {
        return parse(modId, bytes, 1000);
    }

    static MixinInfo parse(String modId, byte[] bytes, int defaultPriority) {
        ClassModel model = ClassFile.of().parse(bytes);
        Annotation mixin = find(model, MIXIN);
        if (mixin == null) {
            return null;
        }
        List<String> targets = new ArrayList<>();
        for (AnnotationValue x : list(element(mixin, "value"))) {
            if (x instanceof AnnotationValue.OfClass c) {
                targets.add(className(c.classSymbol()));
            }
        }
        for (String t : strings(element(mixin, "targets"))) {
            targets.add(t.replace('.', '/'));
        }
        MixinInfo info = new MixinInfo(modId, bytes, model, model.thisClass().asSymbol(), integer(element(mixin, "priority"), defaultPriority),
                find(model, PSEUDO) != null, targets);
        Map<String, Integer> counters = new HashMap<>();
        for (MethodModel m : model.methods()) {
            for (Annotation a : annotations(m)) {
                String descriptor = a.className().stringValue();
                if (!INJECTORS.contains(descriptor)) {
                    // Anything else that names a target method is an injector from a newer library or the mod itself.
                    if (element(a, "method") != null && !descriptor.startsWith(EXPRESSIONS)) {
                        System.err.println("  mixin: [" + modId + "] " + info.simpleName() + "#" + m.methodName().stringValue() + " uses "
                                + descriptor.substring(1, descriptor.length() - 1).replace('/', '.')
                                + ", which Vellum does not support yet, so it does nothing");
                    }
                    continue;
                }
                String key = m.methodName().stringValue() + m.methodType().stringValue();
                String newName = info.handlerNames.computeIfAbsent(key, k -> {
                    int n = counters.merge(m.methodName().stringValue(), 1, Integer::sum) - 1;
                    return "vellum$" + info.simpleName() + "$" + Integer.toHexString(info.desc.descriptorString().hashCode()) + "$"
                            + m.methodName().stringValue() + "$" + n;
                });
                List<At> ats = new ArrayList<>(parseAts(element(a, "at")));
                info.handlers.add(new Handler(descriptor, info, m, newName, m.flags().has(AccessFlag.STATIC), strings(element(a, "method")), ats,
                        parseSlices(element(a, "slice")), a));
            }
        }
        return info;
    }
}
