import java.io.OutputStream;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import jdk.security.jarsigner.JarSigner;

public class SignedModTest {
    static byte[] type(String name) {
        return ClassFile.of().build(ClassDesc.of(name), cb -> cb.withFlags(ClassFile.ACC_PUBLIC));
    }

    static Path signedJar(Path dir) throws Exception {
        Path plain = dir.resolve("plain.jar");
        try (OutputStream out = Files.newOutputStream(plain); JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            jar.write("Manifest-Version: 1.0\nImplementation-Version: 4.2\n".getBytes());
            for (String name : new String[]{"First", "Second"}) {
                jar.putNextEntry(new ZipEntry("demo/" + name + ".class"));
                jar.write(type("demo." + name));
            }
        }
        Path store = dir.resolve("test.p12");
        String pass = "changeit";
        int made = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-keystore",
                store.toString(), "-storepass", pass, "-alias", "test", "-keyalg", "EC", "-dname", "CN=test").inheritIO().start().waitFor();
        MixinTestSupport.eq("a test key was made", 0, made);
        KeyStore keys = KeyStore.getInstance(store.toFile(), pass.toCharArray());
        var chain = CertificateFactory.getInstance("X.509").generateCertPath(Arrays.asList(keys.getCertificateChain("test")));
        Path signed = dir.resolve("signed.jar");
        try (ZipFile in = new ZipFile(plain.toFile()); OutputStream out = Files.newOutputStream(signed)) {
            new JarSigner.Builder((PrivateKey) keys.getKey("test", pass.toCharArray()), chain).build().sign(in, out);
        }
        return signed;
    }

    public static void main(String[] args) {
        MixinTestSupport.run("rewritten and unchanged classes of a signed mod", () -> {
            Path jar = signedJar(Files.createTempDirectory("signed"));
            try (var loader = new ModLoader.ModClassLoader(new URL[]{jar.toUri().toURL()}, SignedModTest.class.getClassLoader())) {
                loader.overrides.put("demo.First", type("demo.First"));
                Class<?> first = loader.loadClass("demo.First");
                Class<?> second = loader.loadClass("demo.Second");
                MixinTestSupport.check("both load into one package", first.getPackageName().equals(second.getPackageName()));
                MixinTestSupport.eq("the manifest is still visible", "4.2", second.getPackage().getImplementationVersion());
                MixinTestSupport.eq("the jar is still the code source", jar.toUri().toURL().toString(),
                        second.getProtectionDomain().getCodeSource().getLocation().toString());
            }
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
