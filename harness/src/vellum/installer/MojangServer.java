package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

final class MojangServer {
    static final long MAX_JSON = 8L << 20;
    static final long MAX_JAR = 512L << 20;

    private MojangServer() {
    }

    static void download(Hosts hosts, String userAgent, String mc, Path dest, Progress progress) throws IOException {
        try {
            String manifestText = new String(Download.bytes(hosts, Hosts.Kind.MOJANG, Hosts.mojangManifest(), MAX_JSON, userAgent),
                    StandardCharsets.UTF_8);
            Map<String, Object> manifest = Js.parseObject(manifestText, "Mojang version manifest");
            String versionUrl = null;
            for (Object o : Js.arr(manifest, "versions", true, "Mojang version manifest")) {
                Map<String, Object> v = Js.element(o, "Mojang version entry");
                if (mc.equals(Js.str(v, "id", false, "Mojang version entry"))) {
                    versionUrl = Js.str(v, "url", true, "Mojang version " + mc);
                    break;
                }
            }
            if (versionUrl == null) {
                throw new IOException("Mojang does not list Minecraft " + mc + ".");
            }
            String verText = new String(Download.bytes(hosts, Hosts.Kind.MOJANG, versionUrl, MAX_JSON, userAgent), StandardCharsets.UTF_8);
            Map<String, Object> ver = Js.parseObject(verText, "Mojang version " + mc);
            Map<String, Object> dl = Js.obj(Js.obj(ver, "downloads", true, "Mojang version " + mc), "server", false, "downloads");
            if (dl.isEmpty()) {
                throw new IOException("Mojang offers no server download for Minecraft " + mc + ".");
            }
            String url = Js.str(dl, "url", true, "server download");
            String sha1 = Js.str(dl, "sha1", true, "server download").toLowerCase(java.util.Locale.ROOT);
            long size = Js.num(dl, "size", -1, "server download");
            if (!sha1.matches("[0-9a-f]{40}") || size <= 0 || size > MAX_JAR) {
                throw new IOException("Mojang's server entry for " + mc + " is not usable.");
            }
            Download.file(hosts, Hosts.Kind.MOJANG, url, dest, new Download.Expect(sha1, null, size), "server.jar", userAgent, progress);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }
}
