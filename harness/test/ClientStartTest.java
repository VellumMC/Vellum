import java.io.OutputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

public class ClientStartTest {
    static byte[] game() {
        ClassDesc self = ClassDesc.of("net.minecraft.client.Minecraft");
        ClassDesc thread = ClassDesc.of("java.lang.Thread");
        return ClassFile.of().build(self, cb -> cb.withField("gameThread", thread, 0).withMethodBody("<init>",
                MethodTypeDesc.of(ConstantDescs.CD_void), ClassFile.ACC_PUBLIC, c -> c.aload(0)
                        .invokespecial(ConstantDescs.CD_Object, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void)).aload(0)
                        .invokestatic(thread, "currentThread", MethodTypeDesc.of(thread)).putfield(self, "gameThread", thread).return_()));
    }

    public static void main(String[] args) {
        MixinTestSupport.run("mods start before the thread lookup", () -> {
            List<String> calls = new ArrayList<>();
            for (var m : ClassFile.of().parse(ModLoader.hookClientInit(game())).methods()) {
                for (var e : m.code().orElseThrow()) {
                    if (e instanceof InvokeInstruction i) {
                        calls.add(i.name().stringValue());
                    }
                }
            }
            MixinTestSupport.eq("order of calls", List.of("<init>", "clientInit", "currentThread"), calls);
            return null;
        });
        MixinTestSupport.run("a mod adds to its class path", () -> {
            Path jar = Files.createTempFile("late", ".jar");
            try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
                zip.putNextEntry(new ZipEntry("late.txt"));
                zip.write('x');
            }
            try (var loader = new ModLoader.ModClassLoader(new URL[0], ClientStartTest.class.getClassLoader())) {
                var add = loader.getClass().getDeclaredMethod("addURL", URL.class);
                add.invoke(loader, jar.toUri().toURL());
                MixinTestSupport.check("the added file is found", loader.findResource("late.txt") != null);
            }
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
