import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class MergeMap {
    final ClassDesc mixin;
    final ClassDesc target;
    final ClassDesc mixinSuper;
    final ClassDesc targetSuper;
    final boolean targetInterface;
    final Map<String, String> methods = new HashMap<>();
    final Map<String, String> fields = new HashMap<>();
    final Set<String> rawMethods = new HashSet<>();
    MergeInner.Relocator inner;

    MergeMap(ClassDesc mixin, ClassDesc target, ClassDesc mixinSuper, ClassDesc targetSuper, boolean targetInterface) {
        this.mixin = mixin;
        this.target = target;
        this.mixinSuper = mixinSuper;
        this.targetSuper = targetSuper;
        this.targetInterface = targetInterface;
    }

    static String methodKey(String name, MethodTypeDesc type) {
        return name + type.descriptorString();
    }

    static String fieldKey(String name, ClassDesc type) {
        return name + ":" + type.descriptorString();
    }

    ClassDesc cls(ClassDesc d) {
        if (d.equals(mixin)) {
            return target;
        }
        if (inner != null && !d.isArray()) {
            return inner.relocate(d);
        }
        if (d.isArray()) {
            ClassDesc component = d.componentType();
            ClassDesc mapped = cls(component);
            return mapped.equals(component) ? d : mapped.arrayType();
        }
        return d;
    }

    MethodTypeDesc type(MethodTypeDesc t) {
        ClassDesc[] params = new ClassDesc[t.parameterCount()];
        for (int i = 0; i < params.length; i++) {
            params[i] = cls(t.parameterType(i));
        }
        return MethodTypeDesc.of(cls(t.returnType()), params);
    }

    ConstantDesc constant(ConstantDesc c) {
        if (c instanceof ClassDesc d) {
            return cls(d);
        }
        if (c instanceof MethodTypeDesc t) {
            return type(t);
        }
        if (c instanceof DirectMethodHandleDesc h) {
            return handle(h);
        }
        if (c instanceof DynamicConstantDesc<?> d) {
            ConstantDesc[] args = d.bootstrapArgs();
            ConstantDesc[] mapped = new ConstantDesc[args.length];
            for (int i = 0; i < args.length; i++) {
                mapped[i] = constant(args[i]);
            }
            DirectMethodHandleDesc bsm = handle(d.bootstrapMethod());
            ClassDesc type = cls(d.constantType());
            if (bsm.equals(d.bootstrapMethod()) && type.equals(d.constantType()) && Arrays.equals(args, mapped)) {
                return c;
            }
            return DynamicConstantDesc.ofNamed(bsm, d.constantName(), type, mapped);
        }
        return c;
    }

    DirectMethodHandleDesc handle(DirectMethodHandleDesc h) {
        ClassDesc owner = h.owner();
        boolean fromMixin = owner.equals(mixin);
        DirectMethodHandleDesc.Kind kind = h.kind();
        String name = h.methodName();
        switch (kind) {
            case GETTER, SETTER, STATIC_GETTER, STATIC_SETTER -> {
                ClassDesc fieldType = ClassDesc.ofDescriptor(h.lookupDescriptor());
                String newName = fromMixin ? fields.getOrDefault(fieldKey(name, fieldType), name) : name;
                return MethodHandleDesc.ofField(kind, cls(owner), newName, cls(fieldType));
            }
            case CONSTRUCTOR -> {
                MethodTypeDesc t = type(MethodTypeDesc.ofDescriptor(h.lookupDescriptor()));
                return MethodHandleDesc.ofConstructor(cls(owner), t.parameterArray());
            }
            default -> {
                MethodTypeDesc lookup = MethodTypeDesc.ofDescriptor(h.lookupDescriptor());
                String key = methodKey(name, lookup);
                String newName = fromMixin ? methods.getOrDefault(key, name) : name;
                MethodTypeDesc newType = rawMethods.contains(key) && fromMixin ? lookup : type(lookup);
                DirectMethodHandleDesc.Kind newKind = fromMixin ? DirectMethodHandleDesc.Kind.valueOf(kind.refKind, targetInterface) : kind;
                return MethodHandleDesc.ofMethod(newKind, cls(owner), newName, newType);
            }
        }
    }
}
