package vellum.installer;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.Supplier;

public final class Bundled {
    public static final String RELEASES = "https://github.com/VellumMC/Vellum/releases/download/";

    private final String version;
    private final List<String> minecraft;
    private final Supplier<InputStream> client;
    private final Supplier<InputStream> server;

    public Bundled(String version, List<String> minecraft, Supplier<InputStream> client, Supplier<InputStream> server) {
        if (!Meta.SAFE_ID.matcher(version).matches()) {
            throw new IllegalArgumentException("bundled version is not usable: " + version);
        }
        if (minecraft.isEmpty()) {
            throw new IllegalArgumentException("bundled Minecraft version is missing");
        }
        for (String m : minecraft) {
            if (!Meta.SAFE_ID.matcher(m).matches()) {
                throw new IllegalArgumentException("bundled Minecraft version is not usable: " + m);
            }
        }
        this.version = version;
        this.minecraft = List.copyOf(minecraft);
        this.client = client;
        this.server = server;
    }

    public static Bundled fromResources(ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream("bundled/info.properties")) {
            if (in == null) {
                return null;
            }
            Properties p = new Properties();
            p.load(in);
            String version = p.getProperty("version", "").strip();
            String mc = p.getProperty("minecraft", p.getProperty("mc", "")).strip();
            List<String> list = new ArrayList<>();
            for (String s : mc.split("[,\\s]+")) {
                if (!s.isEmpty()) {
                    list.add(s);
                }
            }
            Supplier<InputStream> c = () -> loader.getResourceAsStream("bundled/vellum-client.jar");
            Supplier<InputStream> s = () -> loader.getResourceAsStream("bundled/vellum-server.jar");
            if (version.isEmpty() || list.isEmpty() || loader.getResource("bundled/vellum-client.jar") == null
                    || loader.getResource("bundled/vellum-server.jar") == null) {
                return null;
            }
            return new Bundled(version, list, c, s);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    public static Bundled fromResources() {
        return fromResources(Bundled.class.getClassLoader());
    }

    public String version() {
        return version;
    }

    public List<String> minecraft() {
        return minecraft;
    }

    private Artifact describe(Supplier<InputStream> data, String kind, Artifact known) throws IOException {
        java.security.MessageDigest s1 = Fs.digest("SHA-1");
        java.security.MessageDigest s256 = Fs.digest("SHA-256");
        long size = 0;
        try (InputStream in = data.get()) {
            if (in == null) {
                throw new IOException("bundled " + kind + " jar is missing from the installer");
            }
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                s1.update(buf, 0, n);
                s256.update(buf, 0, n);
                size += n;
            }
        }
        if (size == 0) {
            throw new IOException("bundled " + kind + " jar is empty");
        }
        String name = "vellum-" + kind + "-" + version + ".jar";
        String url = known != null ? known.url() : RELEASES + version + "/" + name;
        java.util.HexFormat hf = java.util.HexFormat.of();
        return new Artifact(name, url, hf.formatHex(s1.digest()), hf.formatHex(s256.digest()), size);
    }

    public Pick pick(Meta.Entry known) throws IOException {
        Artifact c = describe(client, "client", known == null ? null : known.client());
        Artifact s = describe(server, "server", known == null ? null : known.server());
        String type = known != null ? known.type() : version.contains("-") ? "prerelease" : "release";
        return new Pick(version, type, minecraft, JarSource.embedded(c, client), JarSource.embedded(s, server), true,
                known == null ? "" : known.releaseTime());
    }
}
