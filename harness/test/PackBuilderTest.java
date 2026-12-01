import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import vellum.auto.Packs;
import vellum.pack.HostPolicy;
import vellum.pack.ModInstall;
import vellum.pack.Modrinth;
import vellum.pack.PackBuilder;

public class PackBuilderTest {
    static String sha512(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(b));
    }

    static String version(String id, String project, String file, byte[] data, String base, String deps) throws Exception {
        return "{\"id\":\"" + id + "\",\"project_id\":\"" + project + "\",\"name\":\"n\",\"version_number\":\"1\",\"version_type\":\"release\","
                + "\"loaders\":[\"fabric\"],\"game_versions\":[\"26.3\"],\"date_published\":\"2026\",\"dependencies\":" + deps + ",\"files\":[{\"url\":\""
                + base + "/cdn/" + file + "\",\"filename\":\"" + file + "\",\"primary\":true,\"size\":" + data.length
                + ",\"hashes\":{\"sha1\":\"\",\"sha512\":\"" + sha512(data) + "\"}}]}";
    }

    public static void main(String[] args) {
        MixinTestSupport.run("a pack is made, filled and emptied", () -> {
            Path tmp = Files.createTempDirectory("builder");
            Path dir = PackBuilder.create(tmp.resolve("packs"), "  My Pack ");
            MixinTestSupport.eq("name", "My Pack", Packs.meta(dir).get("name"));
            Path jar = Files.writeString(tmp.resolve("a-1.0.jar"), "jar");
            PackBuilder.add(dir, jar);
            MixinTestSupport.eq("the jar is in", List.of("a-1.0.jar"), PackBuilder.jars(dir).stream().map(p -> p.getFileName().toString()).toList());
            MixinTestSupport.eq("it is recorded", List.of("mods/a-1.0.jar"), Packs.meta(dir).get("files"));
            PackBuilder.remove(dir, "a-1.0.jar");
            MixinTestSupport.check("it is gone", PackBuilder.jars(dir).isEmpty() && Files.exists(jar));
            try {
                PackBuilder.add(dir, Files.writeString(tmp.resolve("notes.txt"), "x"));
                MixinTestSupport.check("a text file is refused", false);
            } catch (java.io.IOException e) {
                MixinTestSupport.check("a text file is refused", true);
            }
            try {
                PackBuilder.create(tmp.resolve("packs"), "  ");
                MixinTestSupport.check("a blank name is refused", false);
            } catch (java.io.IOException e) {
                MixinTestSupport.check("a blank name is refused", true);
            }
            PackBuilder.delete(dir);
            MixinTestSupport.check("deleted", !Files.exists(dir));
            return null;
        });
        MixinTestSupport.run("a mod is installed with the required mods it lacks", () -> {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            byte[] main = "main".getBytes(StandardCharsets.UTF_8);
            byte[] dep = "dep".getBytes(StandardCharsets.UTF_8);
            byte[] have = "have".getBytes(StandardCharsets.UTF_8);
            Map<String, byte[]> body = Map.of(
                    "/v2/project/mainproj/version", ("[" + version("v1", "mainproj", "main-1.jar", main, base,
                            "[{\"project_id\":\"depproj\",\"dependency_type\":\"required\"},{\"project_id\":\"haveproj\",\"dependency_type\":\"required\"},"
                                    + "{\"project_id\":\"optproj\",\"dependency_type\":\"optional\"}]") + "]").getBytes(StandardCharsets.UTF_8),
                    "/v2/version/v1", version("v1", "mainproj", "main-1.jar", main, base,
                            "[{\"project_id\":\"depproj\",\"dependency_type\":\"required\"},{\"project_id\":\"haveproj\",\"dependency_type\":\"required\"},"
                                    + "{\"project_id\":\"optproj\",\"dependency_type\":\"optional\"}]").getBytes(StandardCharsets.UTF_8),
                    "/v2/project/depproj/version", ("[" + version("v2", "depproj", "dep-1.jar", dep, base, "[]") + "]").getBytes(StandardCharsets.UTF_8),
                    "/v2/version/v2", version("v2", "depproj", "dep-1.jar", dep, base, "[]").getBytes(StandardCharsets.UTF_8),
                    "/v2/version_files", "{\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\":{\"project_id\":\"mainproj\"},\"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\":{\"project_id\":\"depproj\"}}".getBytes(StandardCharsets.UTF_8),
                    "/v2/project/depproj", "{\"slug\":\"dep-lib\",\"title\":\"Dep Lib\"}".getBytes(StandardCharsets.UTF_8),
                    "/v2/project/haveproj", "{\"slug\":\"have-lib\",\"title\":\"Have Lib\"}".getBytes(StandardCharsets.UTF_8),
                    "/cdn/main-1.jar", main, "/cdn/dep-1.jar", dep, "/cdn/have-1.jar", have);
            server.createContext("/", ex -> {
                byte[] b = body.get(ex.getRequestURI().getPath());
                if (b == null) {
                    ex.sendResponseHeaders(404, -1);
                } else {
                    ex.sendResponseHeaders(200, b.length);
                    ex.getResponseBody().write(b);
                }
                ex.close();
            });
            server.start();
            try {
                Path dest = Files.createTempDirectory("modinstall");
                Modrinth api = new Modrinth(base + "/v2", "0.0.0");
                ModInstall.Done done = ModInstall.install(api, HostPolicy.of(true, "127.0.0.1"), "mainproj", "26.3", dest, id -> id.equals("have-lib"),
                        (m, f) -> {
                        }, new AtomicBoolean());
                MixinTestSupport.eq("files", List.of("main-1.jar", "dep-1.jar"), done.files());
                MixinTestSupport.eq("the content arrived", "dep", Files.readString(dest.resolve("dep-1.jar")));
                MixinTestSupport.check("the mod already there was not fetched", !Files.exists(dest.resolve("have-1.jar")));
                MixinTestSupport.check("nothing skipped", done.skipped().isEmpty());
                MixinTestSupport.eq("installed projects are found by hash", java.util.Set.of("mainproj", "depproj"),
                        api.projectsOf(List.of("a".repeat(40), "b".repeat(40))));
            } finally {
                server.stop(0);
            }
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
