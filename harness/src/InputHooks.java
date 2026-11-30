import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.Set;

final class InputHooks {
    private InputHooks() {
    }

    static final ClassDesc STATE = ClassDesc.of("vellum.hooks.ReloadState");

    static byte[] instrument(String name, byte[] bytes) {
        Set<String> methods;
        if (name.equals("net.minecraft.client.MouseHandler")) {
            methods = Set.of("onButton", "onScroll", "onDrop");
        } else if (name.equals("net.minecraft.client.KeyboardHandler")) {
            methods = Set.of("keyPress", "charTyped");
        } else {
            return bytes;
        }
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(
                m -> methods.contains(m.methodName().stringValue()) && m.methodType().stringValue().endsWith(")V"), new CodeTransform() {
                    boolean first = true;

                    @Override
                    public void accept(CodeBuilder cb, CodeElement ce) {
                        if (first) {
                            first = false;
                            Label go = cb.newLabel();
                            cb.getstatic(STATE, "active", ConstantDescs.CD_boolean);
                            cb.ifeq(go);
                            cb.return_();
                            cb.labelBinding(go);
                        }
                        cb.with(ce);
                    }
                }));
    }
}
