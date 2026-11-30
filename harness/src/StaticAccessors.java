import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;

final class StaticAccessors {
    private StaticAccessors() {
    }

    static boolean applies(MixinSpec.MixinInfo info) {
        if (info == null || !info.model.flags().has(AccessFlag.INTERFACE) || info.targets.isEmpty()) {
            return false;
        }
        for (MethodModel m : info.model.methods()) {
            if (isStaticAccessor(m)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isStaticAccessor(MethodModel m) {
        return m.flags().has(AccessFlag.STATIC) && (MixinSpec.find(m, MixinSpec.ACCESSOR) != null || MixinSpec.find(m, MixinSpec.INVOKER) != null);
    }

    static byte[] rewrite(byte[] bytes, MixinSpec.MixinInfo info) {
        ClassDesc target = ClassDesc.ofInternalName(info.targets.get(0));
        ClassFile cf = ClassFile.of();
        ClassTransform t = (cb, ce) -> {
            if (ce instanceof MethodModel m && isStaticAccessor(m)) {
                String name = m.methodName().stringValue();
                MethodTypeDesc type = m.methodTypeSymbol();
                cb.withMethodBody(name, type, m.flags().flagsMask(), code -> {
                    int slot = 0;
                    for (ClassDesc p : type.parameterList()) {
                        TypeKind k = TypeKind.from(p);
                        code.loadLocal(k, slot);
                        slot += k.slotSize();
                    }
                    code.invokestatic(target, name, type);
                    code.return_(TypeKind.from(type.returnType()));
                });
            } else {
                cb.with(ce);
            }
        };
        return cf.transformClass(cf.parse(bytes), t);
    }
}
