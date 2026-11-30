import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import vellum.pack.HostPolicy;
import vellum.pack.Modrinth;

public class ModrinthTest {
    static final List<String> uris = new ArrayList<>();
    static final List<String> agents = new ArrayList<>();
    static byte[] packBytes = "mrpack-content".getBytes(StandardCharsets.UTF_8);

    static String hex(byte[] d) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(d));
    }

    static final String SEARCH = """
            {"hits":[{"project_id":"AANobbMI","project_type":"modpack","slug":"fabulously-optimized","author":"robotkoer",
            "title":"Fabulously Optimized","description":"Improve performance.","categories":["fabric","optimization"],
            "display_categories":["fabric"],"versions":["1.20.1","1.21.1"],"downloads":1234567,"follows":9000,
            "icon_url":"https://cdn.modrinth.com/data/AANobbMI/icon.png","date_created":"2020-01-01T00:00:00Z",
            "latest_version":"1.21.1","license":"MIT","client_side":"required","server_side":"optional","gallery":[]},
            {"project_id":"BBBBBBBB","project_type":"modpack","slug":"other","author":"someone","title":"Other",
            "description":"Another pack","categories":[],"versions":["1.21.1"],"downloads":5}],
            "offset":0,"limit":2,"total_hits":42}""";

    static final String VERSION = """
            {"id":"IJr5fNrE","project_id":"AANobbMI","author_id":"x","featured":true,"name":"Fabulously Optimized 9.0.0",
            "version_number":"9.0.0","changelog":"stuff","dependencies":[],"game_versions":["1.21.1"],"version_type":"release",
            "loaders":["fabric","quilt"],"downloads":10,"date_published":"2024-09-01T10:00:00Z","status":"listed",
            "files":[{"hashes":{"sha1":"%s","sha512":"%s"},"url":"%s","filename":"extra.zip","primary":false,"size":3,"file_type":null},
            {"hashes":{"sha1":"aa","sha512":"%s"},"url":"%s","filename":"fo-9.0.0.mrpack","primary":true,"size":%d}]}""";

    static int expectIo(String name, Runnable01 r, String fragment) {
        try {
            r.run();
            MixinTestSupport.check(name, false);
        } catch (IOException e) {
            boolean ok = fragment == null || e.getMessage().contains(fragment);
            if (!ok) {
                System.out.println("  message: " + e.getMessage());
            }
            MixinTestSupport.check(name, ok);
        } catch (Exception e) {
            MixinTestSupport.check(name + " threw " + e, false);
        }
        return 0;
    }

    interface Runnable01 {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        String sha = hex(packBytes);
        server.createContext("/", ex -> {
            synchronized (uris) {
                uris.add(ex.getRequestURI().getRawPath() + (ex.getRequestURI().getRawQuery() == null ? "" : "?" + ex.getRequestURI().getRawQuery()));
                agents.add(ex.getRequestHeaders().getFirst("User-Agent"));
            }
            String path = ex.getRequestURI().getPath();
            byte[] body;
            int code = 200;
            if (path.equals("/v2/search")) {
                body = SEARCH.getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/project/AANobbMI/version")) {
                body = ("[" + VERSION.formatted("bb", sha, base + "/files/extra.zip", sha, base + "/files/fo.mrpack", packBytes.length) + "]")
                        .getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/IJr5fNrE")) {
                body = VERSION.formatted("bb", sha, base + "/files/extra.zip", sha, base + "/files/fo.mrpack", packBytes.length)
                        .getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/wrongtype")) {
                body = "[1,2]".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/garbage")) {
                body = "<html>oops".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/huge")) {
                body = new byte[(int) Modrinth.MAX_RESPONSE + 100];
                java.util.Arrays.fill(body, (byte) ' ');
            } else if (path.equals("/v2/version/nofiles")) {
                body = "{\"id\":\"nofiles\",\"project_id\":\"p\",\"files\":[]}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/badshape")) {
                body = "{\"project_id\":\"p\",\"files\":[]}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/v2/version/moved")) {
                ex.getResponseHeaders().add("Location", "http://example.invalid/v2/version/x");
                ex.sendResponseHeaders(301, -1);
                ex.close();
                return;
            } else if (path.equals("/files/fo.mrpack")) {
                body = packBytes;
            } else if (path.equals("/files/liar.mrpack")) {
                body = "tampered-content".getBytes(StandardCharsets.UTF_8);
            } else {
                body = "{\"error\":\"not_found\"}".getBytes(StandardCharsets.UTF_8);
                code = path.startsWith("/v2/version/ratelimited") ? 429 : 404;
            }
            ex.sendResponseHeaders(code, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        try {
            run(base, sha);
        } finally {
            server.stop(0);
        }
        System.exit(MixinTestSupport.finish());
    }

    static void run(String base, String sha) throws Exception {
        Modrinth api = new Modrinth(base + "/v2/", "0.3.1");
        MixinTestSupport.eq("user agent is generic", "vellum-loader/0.3.1", api.userAgent());

        Modrinth.SearchResult res = api.search("fabulously optimized", "fabric", "1.21.1", "modpack", 2, 0);
        MixinTestSupport.eq("search returns both hits", 2, res.hits().size());
        MixinTestSupport.eq("total hits", 42L, res.total());
        MixinTestSupport.eq("limit echoed", 2, res.limit());
        Modrinth.Hit h = res.hits().get(0);
        MixinTestSupport.eq("hit project id", "AANobbMI", h.projectId());
        MixinTestSupport.eq("hit slug", "fabulously-optimized", h.slug());
        MixinTestSupport.eq("hit title", "Fabulously Optimized", h.title());
        MixinTestSupport.eq("hit author", "robotkoer", h.author());
        MixinTestSupport.eq("hit downloads", 1234567L, h.downloads());
        MixinTestSupport.eq("hit type", "modpack", h.projectType());
        MixinTestSupport.eq("hit categories", List.of("fabric", "optimization"), h.categories());
        MixinTestSupport.eq("hit versions", List.of("1.20.1", "1.21.1"), h.versions());
        MixinTestSupport.eq("hit without optional fields", "", res.hits().get(1).iconUrl());
        String q = uris.get(0);
        MixinTestSupport.check("search path", q.startsWith("/v2/search?"));
        String facets = URLDecoder.decode(q.substring(q.indexOf("facets=") + 7).split("&")[0], StandardCharsets.UTF_8);
        MixinTestSupport.eq("facets carry type, loader and version",
                "[[\"project_type:modpack\"],[\"categories:fabric\"],[\"versions:1.21.1\"]]", facets);
        MixinTestSupport.check("query is encoded", q.contains("query=fabulously+optimized") || q.contains("query=fabulously%20optimized"));
        api.search("", "", "", "mod", 500, -3);
        String q2 = uris.get(uris.size() - 1);
        MixinTestSupport.check("limit clamped and offset floored", q2.contains("limit=100") && q2.contains("offset=0"));
        MixinTestSupport.check("no loader facet when unset", !URLDecoder.decode(q2, StandardCharsets.UTF_8).contains("categories:"));
        try {
            api.search("x", "fabric", "1.21\"],[\"evil", "modpack", 5, 0);
            MixinTestSupport.check("facet injection refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("facet injection refused", true);
        }
        try {
            api.search("x", "", "", "virus", 5, 0);
            MixinTestSupport.check("unknown project type refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("unknown project type refused", true);
        }

        List<Modrinth.Version> versions = api.versions("AANobbMI", "fabric", "1.21.1");
        MixinTestSupport.eq("one version", 1, versions.size());
        Modrinth.Version v = versions.get(0);
        MixinTestSupport.eq("version id", "IJr5fNrE", v.id());
        MixinTestSupport.eq("version number", "9.0.0", v.versionNumber());
        MixinTestSupport.eq("version type", "release", v.versionType());
        MixinTestSupport.eq("version loaders", List.of("fabric", "quilt"), v.loaders());
        MixinTestSupport.eq("version game versions", List.of("1.21.1"), v.gameVersions());
        MixinTestSupport.eq("two files", 2, v.files().size());
        Modrinth.VersionFile f = v.primaryFile();
        MixinTestSupport.eq("primary file picked", "fo-9.0.0.mrpack", f.filename());
        MixinTestSupport.eq("primary sha512", sha, f.sha512());
        MixinTestSupport.eq("primary size", (long) "mrpack-content".length(), f.size());
        MixinTestSupport.check("primary url", f.url().endsWith("/files/fo.mrpack"));
        String vq = URLDecoder.decode(uris.get(uris.size() - 1), StandardCharsets.UTF_8);
        MixinTestSupport.check("version filters sent", vq.contains("loaders=[\"fabric\"]") && vq.contains("game_versions=[\"1.21.1\"]"));
        api.versions("AANobbMI", null, null);
        MixinTestSupport.eq("no filters means no query", "/v2/project/AANobbMI/version", uris.get(uris.size() - 1));
        MixinTestSupport.eq("single version lookup", "IJr5fNrE", api.version("IJr5fNrE").id());
        for (String badId : new String[]{"../x", "a/b", "a?b", "", "a b"}) {
            try {
                api.version(badId);
                MixinTestSupport.check("id refused: '" + badId + "'", false);
            } catch (IllegalArgumentException e) {
                MixinTestSupport.check("id refused: '" + badId + "'", true);
            }
        }

        MixinTestSupport.check("every request used the generic user agent", !agents.isEmpty()
                && agents.stream().allMatch("vellum-loader/0.3.1"::equals));
        MixinTestSupport.check("user agent has no host or user detail", !api.userAgent().contains(System.getProperty("user.name"))
                && api.userAgent().matches("vellum-loader/[0-9A-Za-z._+-]+"));
        try {
            new Modrinth(base, "my name@home");
            MixinTestSupport.check("odd version string refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("odd version string refused", true);
        }
        try {
            new Modrinth("file:///etc", "1");
            MixinTestSupport.check("non http base refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("non http base refused", true);
        }

        expectIo("404 gives a clear message", () -> api.version("missing"), "404");
        expectIo("429 gives a clear message", () -> api.version("ratelimited"), "429");
        expectIo("wrong top level type refused", () -> api.version("wrongtype"), "not an object");
        expectIo("invalid json refused", () -> api.version("garbage"), "invalid JSON");
        expectIo("oversize response refused", () -> api.version("huge"), "larger than");
        expectIo("missing id field refused", () -> api.version("badshape"), "unexpected version response");
        expectIo("redirects are not followed", () -> api.version("moved"), "redirect");
        MixinTestSupport.eq("empty file list is parsed", 0, api.version("nofiles").files().size());
        try {
            api.version("nofiles").primaryFile();
            MixinTestSupport.check("primaryFile without files fails", false);
        } catch (IllegalStateException e) {
            MixinTestSupport.check("primaryFile without files fails", e.getMessage().contains("no files"));
        }
        expectIo("unreachable server reported", () -> new Modrinth("http://127.0.0.1:1/v2", "1").version("x"), null);

        Path tmp = Files.createTempDirectory("modrinth");
        HostPolicy local = HostPolicy.of(true, "127.0.0.1");
        Path dest = tmp.resolve("dl/pack.mrpack");
        api.downloadPack(f, dest, local, new AtomicBoolean());
        MixinTestSupport.eq("pack downloaded and verified", "mrpack-content", Files.readString(dest));
        MixinTestSupport.check("no part file left", !Files.exists(tmp.resolve("dl/pack.mrpack.part")));
        Modrinth.VersionFile liar = new Modrinth.VersionFile(f.url().replace("fo.mrpack", "liar.mrpack"), "liar.mrpack", true, 16, "", sha);
        Path dest2 = tmp.resolve("dl/liar.mrpack");
        expectIo("hash mismatch refused", () -> api.downloadPack(liar, dest2, local, new AtomicBoolean()), "sha512");
        MixinTestSupport.check("nothing left after the mismatch", !Files.exists(dest2) && !Files.exists(tmp.resolve("dl/liar.mrpack.part")));
        Modrinth.VersionFile big = new Modrinth.VersionFile(f.url(), "x", true, 3, "", sha);
        expectIo("body larger than announced refused", () -> api.downloadPack(big, tmp.resolve("dl/big"), local, new AtomicBoolean()), "larger");
        expectIo("download host policy applies", () -> api.downloadPack(f, tmp.resolve("dl/p2"), HostPolicy.MODRINTH, new AtomicBoolean()),
                "https");
        Modrinth.VersionFile nohash = new Modrinth.VersionFile(f.url(), "x", true, 14, "", "");
        expectIo("a file without sha512 refused", () -> api.downloadPack(nohash, tmp.resolve("dl/p3"), local, new AtomicBoolean()), "sha512");
        expectIo("cancel stops a download", () -> api.downloadPack(f, tmp.resolve("dl/p4"), local, new AtomicBoolean(true)), "cancel");
        MixinTestSupport.check("cancel leaves nothing", !Files.exists(tmp.resolve("dl/p4")) && !Files.exists(tmp.resolve("dl/p4.part")));
    }
}
