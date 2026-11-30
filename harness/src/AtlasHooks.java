import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.concurrent.CompletableFuture;

public final class AtlasHooks {
    private AtlasHooks() {
    }

    static final String SPRITE_LOADER = "net.minecraft.client.renderer.texture.SpriteLoader";

    static byte[] instrument(byte[] bytes) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(
                m -> m.methodName().equalsString("loadAndStitch"), (cb, ce) -> {
                    if (ce instanceof ReturnInstruction r && r.opcode() == Opcode.ARETURN) {
                        cb.aload(2);
                        cb.invokestatic(ClassDesc.of("AtlasHooks"), "timed", MethodTypeDesc.of(ConstantDescs.CD_Object,
                                ConstantDescs.CD_Object, ConstantDescs.CD_Object));
                        cb.checkcast(ClassDesc.of("java.util.concurrent.CompletableFuture"));
                    }
                    cb.with(ce);
                }));
    }

    public static Object timed(Object future, Object id) {
        long t0 = System.nanoTime();
        String name = String.valueOf(id);
        ((CompletableFuture<?>) future).whenComplete((v, t) ->
                BootLoop.ERR.println("  atlas " + name + " loaded in " + (System.nanoTime() - t0) / 1_000_000 + " ms"));
        return future;
    }
}
