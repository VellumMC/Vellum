import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.function.Predicate;

final class JournalHooks {
    private JournalHooks() {
    }

    static final ClassDesc JOURNAL = ClassDesc.of("vellum.link.Journal");

    static byte[] instrument(String name, byte[] bytes) {
        switch (name) {
            case "net.minecraft.core.MappedRegistry":
                return atStart(bytes, m -> m.methodName().equalsString("register")
                        && m.methodType().stringValue().startsWith("(Lnet/minecraft/resources/ResourceKey;Ljava/lang/Object;"), "registry", 1);
            case "net.fabricmc.fabric.impl.base.event.ArrayBackedEvent":
                return atStart(bytes, m -> m.methodName().equalsString("register") && m.methodType().stringValue().endsWith(";Ljava/lang/Object;)V"), "event", 2);
            case "net.minecraft.client.KeyMapping":
                return atReturn(bytes);
            default:
                return bytes;
        }
    }

    static byte[] atStart(byte[] bytes, Predicate<MethodModel> which, String hook, int secondSlot) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(which, new CodeTransform() {
            boolean first = true;

            @Override
            public void accept(java.lang.classfile.CodeBuilder cb, java.lang.classfile.CodeElement ce) {
                if (first) {
                    first = false;
                    cb.aload(0);
                    cb.aload(secondSlot);
                    cb.invokestatic(JOURNAL, hook, MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object, ConstantDescs.CD_Object));
                }
                cb.with(ce);
            }
        }));
    }

    static byte[] atReturn(byte[] bytes) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(m -> m.methodName().equalsString("<init>"), (cb, ce) -> {
            if (ce instanceof ReturnInstruction) {
                cb.aload(0);
                cb.invokestatic(JOURNAL, "keybind", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object));
            }
            cb.with(ce);
        }));
    }
}
