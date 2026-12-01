import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;

final class UiHooks {
    private UiHooks() {
    }

    static final ClassDesc UI = ClassDesc.of("vellum.ui.VellumUi");
    static final String MOJANG_APP_ID = "com.mojang.minecraft";
    static final String APP_ID = "net.vellum.game";
    static final ClassDesc TITLE = ClassDesc.of("vellum.auto.WindowTitle");
    static final ClassDesc BRANDS = ClassDesc.of("vellum.status.BrandSink");
    static final ClassDesc WINDOW_ICON = ClassDesc.of("vellum.ui.WindowIcon");
    static final ClassDesc SINK = ClassDesc.of("vellum.status.StatusSink");
    static final ClassDesc CODEC_WRAP = ClassDesc.of("vellum.status.StatusCodec");
    static final ClassDesc CODEC = ClassDesc.of("com.mojang.serialization.Codec");
    static final ClassDesc STATUS = ClassDesc.of("net.minecraft.network.protocol.status.ServerStatus");
    static final ClassDesc SERVER_DATA = ClassDesc.of("net.minecraft.client.multiplayer.ServerData");
    static final ClassDesc GRAPHICS = ClassDesc.of("net.minecraft.client.gui.GuiGraphicsExtractor");
    static final ClassDesc ENTRY = ClassDesc.of("net.minecraft.client.gui.screens.multiplayer.ServerSelectionList$OnlineServerEntry");
    static final ClassDesc SCREEN = ClassDesc.of("net.minecraft.client.gui.screens.Screen");
    static final ClassDesc BUTTON = ClassDesc.of("net.minecraft.client.gui.components.Button");
    static final ClassDesc LISTENER = ClassDesc.of("net.minecraft.client.gui.components.events.GuiEventListener");
    static final ClassDesc STATUS_PACKET = ClassDesc.of("net.minecraft.network.protocol.status.ClientboundStatusResponsePacket");

    static byte[] instrument(String name, byte[] bytes, ClassLoader loader) {
        return switch (name) {
            case "net.minecraft.client.gui.screens.TitleScreen" -> transform(loader, bytes, "init", "()V", new TitleButton(name));
            case "net.minecraft.client.gui.screens.multiplayer.ServerSelectionList" -> transform(loader, bytes, "<init>", null, new RowHeight());
            case "net.minecraft.client.gui.screens.multiplayer.ServerSelectionList$OnlineServerEntry" ->
                    transform(loader, bytes, "extractContent", null, new EntryLine());
            case "net.minecraft.client.multiplayer.ServerStatusPinger$1" -> transform(loader, bytes, "handleStatusResponse", null, new PingSeen());
            case "net.minecraft.network.protocol.status.ServerStatus" -> transform(loader, bytes, "<clinit>", null, new CodecWrap());
            case "net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl" ->
                    transform(loader, bytes, "handleCustomPayload", null, new BrandSeen(name));
            case "net.minecraft.client.Minecraft" -> transform(loader, bytes, "createTitle", "()Ljava/lang/String;", new Title());
            case "com.mojang.blaze3d.platform.IconSet" -> transform(loader, bytes, "getStandardIcons", null, new WindowIcons());
            case "com.mojang.blaze3d.systems.RenderSystem" -> appId(loader, bytes);
            default -> bytes;
        };
    }

    // The desktop picks a taskbar icon by app ID, and Mojang's ID matches the official launcher's entry instead of the window icon.
    static byte[] appId(ClassLoader loader, byte[] bytes) {
        ClassFile cf = classFile(loader);
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies((cb, ce) -> {
            if (ce instanceof ConstantInstruction c && MOJANG_APP_ID.equals(c.constantValue())) {
                cb.ldc(APP_ID);
            } else {
                cb.with(ce);
            }
        }));
    }

    static ClassFile classFile(ClassLoader loader) {
        return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                java.lang.classfile.ClassHierarchyResolver.defaultResolver().orElse(java.lang.classfile.ClassHierarchyResolver.ofResourceParsing(loader))));
    }

    static byte[] transform(ClassLoader loader, byte[] bytes, String method, String desc, CodeTransform t) {
        ClassFile cf = classFile(loader);
        return cf.transformClass(cf.parse(bytes), ClassTransform.transformingMethodBodies(
                m -> m.methodName().stringValue().equals(method) && (desc == null || m.methodType().stringValue().equals(desc)), t));
    }

    static final class BrandSeen implements CodeTransform {
        final ClassDesc self;

        BrandSeen(String name) {
            this.self = ClassDesc.of(name);
        }

        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            cb.with(ce);
            if (ce instanceof FieldInstruction f && f.opcode() == Opcode.PUTFIELD && f.name().stringValue().equals("serverBrand")) {
                cb.aload(0);
                cb.getfield(self, "serverData", SERVER_DATA);
                cb.aload(0);
                cb.getfield(self, "serverBrand", ConstantDescs.CD_String);
                cb.invokestatic(BRANDS, "seen", MethodTypeDesc.of(ConstantDescs.CD_void, SERVER_DATA, ConstantDescs.CD_String));
            }
        }
    }

    static final class Title implements CodeTransform {
        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (ce instanceof ReturnInstruction) {
                cb.invokestatic(TITLE, "of", MethodTypeDesc.of(ConstantDescs.CD_String, ConstantDescs.CD_String));
            }
            cb.with(ce);
        }
    }

    static final class WindowIcons implements CodeTransform {
        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (ce instanceof ReturnInstruction) {
                cb.invokestatic(WINDOW_ICON, "icons", MethodTypeDesc.of(ConstantDescs.CD_List, ConstantDescs.CD_List));
            }
            cb.with(ce);
        }
    }

    static final class TitleButton implements CodeTransform {
        final ClassDesc self;

        TitleButton(String name) {
            this.self = ClassDesc.of(name);
        }

        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (ce instanceof ReturnInstruction) {
                cb.aload(0);
                cb.aload(0);
                cb.invokestatic(UI, "titleButton", MethodTypeDesc.of(BUTTON, SCREEN));
                cb.invokevirtual(self, "addRenderableWidget", MethodTypeDesc.of(LISTENER, LISTENER));
                cb.pop();
            }
            cb.with(ce);
        }
    }

    static final class RowHeight implements CodeTransform {
        boolean done;

        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (!done && ce instanceof InvokeInstruction i && i.opcode() == Opcode.INVOKESPECIAL && i.name().stringValue().equals("<init>")
                    && i.owner().asInternalName().endsWith("ObjectSelectionList")) {
                done = true;
                cb.bipush(20);
                cb.iadd();
            }
            cb.with(ce);
        }
    }

    static final class EntryLine implements CodeTransform {
        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (ce instanceof ReturnInstruction) {
                cb.aload(0);
                cb.aload(1);
                cb.invokestatic(UI, "entryLine", MethodTypeDesc.of(ConstantDescs.CD_void, ENTRY, GRAPHICS));
            }
            cb.with(ce);
        }
    }

    static final class PingSeen implements CodeTransform {
        boolean first = true;

        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (first) {
                first = false;
                cb.aload(0);
                cb.getfield(ClassDesc.of("net.minecraft.client.multiplayer.ServerStatusPinger$1"), "val$data", SERVER_DATA);
                cb.aload(1);
                cb.invokevirtual(STATUS_PACKET, "status", MethodTypeDesc.of(STATUS));
                cb.invokestatic(SINK, "seen", MethodTypeDesc.of(ConstantDescs.CD_void, SERVER_DATA, STATUS));
            }
            cb.with(ce);
        }
    }

    static final class CodecWrap implements CodeTransform {
        @Override
        public void accept(CodeBuilder cb, CodeElement ce) {
            if (ce instanceof ReturnInstruction) {
                cb.getstatic(STATUS, "CODEC", CODEC);
                cb.invokestatic(CODEC_WRAP, "wrap", MethodTypeDesc.of(CODEC, CODEC));
                cb.putstatic(STATUS, "CODEC", CODEC);
            }
            cb.with(ce);
        }
    }
}
