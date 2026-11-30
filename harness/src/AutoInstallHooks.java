import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.function.Predicate;

final class AutoInstallHooks {
    private AutoInstallHooks() {
    }

    static final ClassDesc SERVER = ClassDesc.of("vellum.autoinstall.ServerBridge");
    static final ClassDesc CLIENT = ClassDesc.of("vellum.autoinstall.ClientBridge");
    static final ClassDesc IDENTIFIER = ClassDesc.of("net.minecraft.resources.Identifier");
    static final ClassDesc BUF = ClassDesc.of("net.minecraft.network.FriendlyByteBuf");
    static final ClassDesc QUERY = ClassDesc.of("net.minecraft.network.protocol.login.custom.CustomQueryPayload");
    static final ClassDesc ANSWER = ClassDesc.of("net.minecraft.network.protocol.login.custom.CustomQueryAnswerPayload");

    static byte[] instrument(String name, byte[] bytes) {
        switch (name) {
            case "net.minecraft.server.network.ServerLoginPacketListenerImpl":
                return guard(guard(bytes, "verifyLoginAndFinishConnectionSetup", "serverDefer", SERVER), "handleCustomQueryPacket", "serverAnswer", SERVER);
            case "net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl":
                return guard(bytes, "handleCustomQuery", "clientQuery", CLIENT);
            case "net.minecraft.network.protocol.login.ClientboundCustomQueryPacket":
                return early(bytes, "readPayload", false);
            case "net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket":
                return early(bytes, "readPayload", true);
            default:
                return bytes;
        }
    }

    static byte[] transform(byte[] bytes, Predicate<MethodModel> which, java.util.function.Supplier<CodeTransform> t) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(which, t.get()));
    }

    static byte[] guard(byte[] bytes, String method, String hook, ClassDesc bridge) {
        return transform(bytes, m -> m.methodName().equalsString(method) && m.methodType().stringValue().endsWith(")V"), () -> new CodeTransform() {
            boolean first = true;

            @Override
            public void accept(CodeBuilder cb, CodeElement ce) {
                if (first) {
                    first = false;
                    java.lang.classfile.Label go = cb.newLabel();
                    cb.aload(0);
                    cb.aload(1);
                    cb.invokestatic(bridge, hook, MethodTypeDesc.of(ConstantDescs.CD_boolean, ConstantDescs.CD_Object, ConstantDescs.CD_Object));
                    cb.ifeq(go);
                    cb.return_();
                    cb.labelBinding(go);
                }
                cb.with(ce);
            }
        });
    }

    static byte[] early(byte[] bytes, String method, boolean answer) {
        return transform(bytes, m -> m.methodName().equalsString(method) && m.flags().has(java.lang.reflect.AccessFlag.STATIC)
                && (answer ? m.methodType().stringValue().startsWith("(ILnet/minecraft/network/FriendlyByteBuf;)")
                : m.methodType().stringValue().startsWith("(Lnet/minecraft/resources/Identifier;")), () -> new CodeTransform() {
            boolean first = true;

            @Override
            public void accept(CodeBuilder cb, CodeElement ce) {
                if (first) {
                    first = false;
                    java.lang.classfile.Label go = cb.newLabel();
                    if (answer) {
                        cb.iload(0);
                        cb.aload(1);
                        cb.invokestatic(SERVER, "readAnswer", MethodTypeDesc.of(ANSWER, ConstantDescs.CD_int, BUF));
                    } else {
                        cb.aload(0);
                        cb.aload(1);
                        cb.invokestatic(CLIENT, "readOffer", MethodTypeDesc.of(QUERY, IDENTIFIER, BUF));
                    }
                    cb.dup();
                    cb.ifnull(go);
                    cb.areturn();
                    cb.labelBinding(go);
                    cb.pop();
                }
                cb.with(ce);
            }
        });
    }
}
