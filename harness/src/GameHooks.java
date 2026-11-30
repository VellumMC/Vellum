import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;

public final class GameHooks {
    private GameHooks() {
    }

    static final String GUI = "net.minecraft.client.gui.Gui";

    static boolean applies(String name) {
        return name.equals(GUI);
    }

    static byte[] instrument(String name, byte[] bytes) {
        ClassFile cf = ClassFile.of();
        ClassModel cm = cf.parse(bytes);
        ClassDesc self = cm.thisClass().asSymbol();
        ClassDesc state = ClassDesc.of("vellum.hooks.ReloadState");
        ClassDesc overlay = ClassDesc.of("vellum.overlay.ReloadOverlay");
        ClassDesc graphics = ClassDesc.of("net.minecraft.client.gui.GuiGraphicsExtractor");
        int[] slot = {-1};
        boolean[] found = {false};
        byte[] out = cf.transformClass(cm, (cb, ce) -> {
            if (ce instanceof MethodModel m && m.methodName().equalsString("extractRenderState")
                    && m.methodType().stringValue().startsWith("(Lnet/minecraft/client/DeltaTracker;")) {
                found[0] = true;
                MethodTypeDesc type = m.methodTypeSymbol();
                int flags = (m.flags().flagsMask() & ~(ClassFile.ACC_PUBLIC | ClassFile.ACC_PROTECTED)) | ClassFile.ACC_PRIVATE;
                boolean[] created = {false};
                cb.withMethod("vellum$extractRenderState", type, flags, mb -> mb.transform(m, MethodTransform.transformingCode((codeB, codeE) -> {
                    codeB.with(codeE);
                    if (codeE instanceof InvokeInstruction i && i.name().equalsString("<init>")
                            && i.owner().asInternalName().equals("net/minecraft/client/gui/GuiGraphicsExtractor")) {
                        created[0] = true;
                    } else if (created[0] && codeE instanceof StoreInstruction s) {
                        slot[0] = s.slot();
                        created[0] = false;
                        codeB.aload(s.slot());
                        codeB.putstatic(overlay, "current", graphics);
                    }
                })));
                cb.withMethodBody("extractRenderState", type, ClassFile.ACC_PUBLIC, c -> {
                                c.aload(0);
                    c.aload(1);
                    c.iload(2);
                    c.iload(3);
                    c.invokevirtual(self, "vellum$extractRenderState", type);
                    c.invokestatic(overlay, "drawCurrent", MethodTypeDesc.of(ConstantDescs.CD_void));
                    c.return_();
                });
            } else {
                cb.with(ce);
            }
        });
        BootLoop.ERR.println("  game hook on " + name + ": found=" + found[0] + " slot=" + slot[0]);
        return out;
    }
}
