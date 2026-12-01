package vellum.installer.ui;

import java.io.IOException;
import vellum.installer.Bundled;
import vellum.installer.Catalog;
import vellum.installer.Meta;

public final class Demo {
    private Demo() {
    }

    private static String art(String kind, String v) {
        return "{\"name\":\"vellum-" + kind + "-" + v + ".jar\",\"url\":\"https://github.com/VellumMC/Vellum/releases/download/" + v + "/vellum-"
                + kind + "-" + v + ".jar\",\"sha1\":\"" + "a".repeat(40) + "\",\"sha256\":\"" + "b".repeat(64) + "\",\"size\":2048}";
    }

    private static String entry(String v, String type, String time, String mc) {
        return "{\"version\":\"" + v + "\",\"type\":\"" + type + "\",\"releaseTime\":\"" + time + "\",\"minecraft\":[" + mc + "],\"client\":"
                + art("client", v) + ",\"server\":" + art("server", v) + ",\"prism\":null}";
    }

    public static vellum.installer.PrismProcs.Runner fakeExtract() {
        return (cmd, dir, timeout) -> {
            java.nio.file.Path root = dir.resolve("squashfs-root");
            java.nio.file.Path bin = root.resolve("shared").resolve("bin").resolve("prismlauncher");
            java.nio.file.Files.createDirectories(bin.getParent());
            java.nio.file.Files.write(bin, binary());
            bin.toFile().setExecutable(true);
            java.nio.file.Files.writeString(root.resolve("AppRun"), "#!/bin/sh\n");
            root.resolve("AppRun").toFile().setExecutable(true);
            return new vellum.installer.PrismProcs.Result(0, "", false);
        };
    }

    public static byte[] appImage() {
        byte[] b = new byte[4096];
        new java.util.Random(3).nextBytes(b);
        b[0] = 0x7f;
        b[1] = 'E';
        b[2] = 'L';
        b[3] = 'F';
        b[8] = 'A';
        b[9] = 'I';
        b[10] = 2;
        return b;
    }

    public static byte[] binary() {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        java.util.Random r = new java.util.Random(7);
        for (String lit : new String[]{"com.mumfrey.liteloader", "LiteLoader", "liteloader"}) {
            for (int i = 0; i < 300; i++) {
                o.write(1 + r.nextInt(255));
            }
            o.write(0);
            o.writeBytes(lit.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            o.write(0);
        }
        for (int i = 0; i < 300; i++) {
            o.write(1 + r.nextInt(255));
        }
        return o.toByteArray();
    }

    public static Catalog catalog(Bundled bundled) {
        Meta meta = Meta.parse("{\"formatVersion\":1,\"latest\":{\"release\":\"0.2.0\",\"prerelease\":\"0.3.0-rc1\"},\"versions\":["
                + entry("0.3.0-rc1", "prerelease", "2026-04-01T00:00:00+00:00", "\"26.3\"") + ","
                + entry("0.2.0", "release", "2026-03-01T00:00:00+00:00", "\"26.3\",\"26.2\"") + ","
                + entry("0.1.1", "release", "2026-02-10T00:00:00+00:00", "\"26.2\"") + ","
                + entry("0.1.0", "release", "2026-02-01T00:00:00+00:00", "\"26.2\",\"26.1\"") + "]}");
        try {
            return new Catalog(bundled == null ? null : bundled.pick(null), meta);
        } catch (IOException e) {
            return new Catalog(null, meta);
        }
    }
}
