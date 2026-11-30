import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.vellum.JSONParser;
import vellum.installer.Artifact;
import vellum.installer.Bundled;
import vellum.installer.Catalog;
import vellum.installer.Cli;
import vellum.installer.DefaultDirs;
import vellum.installer.Hosts;
import vellum.installer.JarSource;
import vellum.installer.Meta;
import vellum.installer.OfficialInstall;
import vellum.installer.Palette;
import vellum.installer.Pick;
import vellum.installer.PrismExport;
import vellum.installer.Progress;
import vellum.installer.Report;
import vellum.installer.ServerInstall;
import vellum.installer.ThemeDetect;

public class InstallerTest {
    static HttpServer server;
    static String base;
    static final Map<String, byte[]> served = new ConcurrentHashMap<>();
    static final String AGENT = "installer-test";

    static String hex(String alg, byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(alg).digest(data));
    }

    static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> json(Path p) throws IOException {
        return (Map<String, Object>) JSONParser.parseObject(read(p));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    static List<Object> arr(Object o) {
        return (List<Object>) o;
    }

    static List<String> files(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return List.of();
        }
        try (var s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
    }

    static byte[] clientJar(String v) {
        return b("client-jar-" + v + "-" + "x".repeat(300));
    }

    static byte[] serverJar(String v) {
        return b("server-jar-" + v + "-" + "y".repeat(200));
    }

    static String artifact(String name, String url, byte[] data) throws Exception {
        return "{\"name\":\"" + name + "\",\"url\":\"" + url + "\",\"sha1\":\"" + hex("SHA-1", data) + "\",\"sha256\":\""
                + hex("SHA-256", data) + "\",\"size\":" + data.length + "}";
    }

    static String entry(String v, String type, String time, String mcs) throws Exception {
        served.put("f/vellum-client-" + v + ".jar", clientJar(v));
        served.put("f/vellum-server-" + v + ".jar", serverJar(v));
        return "{\"version\":\"" + v + "\",\"type\":\"" + type + "\",\"releaseTime\":\"" + time + "\",\"minecraft\":[" + mcs + "],\"client\":"
                + artifact("vellum-client-" + v + ".jar", base + "/f/vellum-client-" + v + ".jar", clientJar(v)) + ",\"server\":"
                + artifact("vellum-server-" + v + ".jar", base + "/f/vellum-server-" + v + ".jar", serverJar(v)) + ",\"prism\":\"net.vellum/" + v
                + ".json\"}";
    }

    static String metaJson() throws Exception {
        return "{\"formatVersion\":1,\"latest\":{\"release\":\"1.1.0\",\"prerelease\":\"1.2.0-rc1\"},\"versions\":["
                + entry("1.2.0-rc1", "prerelease", "2026-03-01T00:00:00+00:00", "\"26.3\"") + ","
                + entry("1.1.0", "release", "2026-02-01T00:00:00+00:00", "\"26.3\",\"26.2\"") + ","
                + entry("1.0.0", "release", "2026-01-01T00:00:00+00:00", "\"26.2\"") + "]}";
    }

    static String badMeta(String replaceFrom, String replaceTo) throws Exception {
        return metaJson().replace(replaceFrom, replaceTo);
    }

    static Path tmp;
    static int dirs;

    static Path fresh(String name) throws IOException {
        return Files.createDirectories(tmp.resolve(name + (dirs++)));
    }

    static boolean fails(String name, Throwable[] holder, String fragment) {
        Throwable t = holder[0];
        boolean ok = t != null && (fragment == null || String.valueOf(t.getMessage()).contains(fragment));
        if (!ok) {
            System.out.println("  got: " + t);
        }
        MixinTestSupport.check(name, ok);
        return ok;
    }

    interface Body {
        void run() throws Exception;
    }

    static Throwable[] thrown(Body body) {
        try {
            body.run();
            return new Throwable[]{null};
        } catch (Throwable t) {
            return new Throwable[]{t};
        }
    }

    static Pick pick(String v, String mcs, boolean prerelease) throws Exception {
        served.put("f/vellum-client-" + v + ".jar", clientJar(v));
        served.put("f/vellum-server-" + v + ".jar", serverJar(v));
        Artifact c = new Artifact("vellum-client-" + v + ".jar", base + "/f/vellum-client-" + v + ".jar", hex("SHA-1", clientJar(v)),
                hex("SHA-256", clientJar(v)), clientJar(v).length);
        Artifact s = new Artifact("vellum-server-" + v + ".jar", base + "/f/vellum-server-" + v + ".jar", hex("SHA-1", serverJar(v)),
                hex("SHA-256", serverJar(v)), serverJar(v).length);
        return new Pick(v, prerelease ? "prerelease" : "release", List.of(mcs.split(",")), JarSource.remote(c), JarSource.remote(s), false);
    }

    static Bundled bundled(String v, String... mc) {
        return new Bundled(v, List.of(mc), () -> new ByteArrayInputStream(clientJar(v)), () -> new ByteArrayInputStream(serverJar(v)));
    }

    static final Hosts LOCAL = Hosts.local("127.0.0.1");
    static final Hosts NOTHING = new Hosts(vellum.pack.HostPolicy.of(false), vellum.pack.HostPolicy.of(false),
            vellum.pack.HostPolicy.of(false), false);

    static String profiles() {
        return "{\n  \"profiles\": {\n    \"abc123\": {\"name\": \"Other\", \"lastVersionId\": \"1.20\", \"type\": \"custom\", \"javaArgs\": \"-Xmx3G\"},\n"
                + "    \"latest-release\": {\"type\": \"latest-release\", \"lastVersionId\": \"latest-release\"}\n  },\n"
                + "  \"settings\": {\"enableSnapshots\": true, \"crashAssistance\": false},\n  \"version\": 3,\n  \"clientToken\": \"tok\"\n}\n";
    }

    static Path gameDir(boolean withVanilla, String mc, String profilesText) throws IOException {
        Path g = fresh("mc");
        if (withVanilla) {
            Files.createDirectories(g.resolve("versions").resolve(mc));
            Files.writeString(g.resolve("versions").resolve(mc).resolve(mc + ".json"), "{\"id\":\"" + mc + "\"}");
        }
        if (profilesText != null) {
            Files.writeString(g.resolve("launcher_profiles.json"), profilesText);
        }
        return g;
    }

    static int cli(StringBuilder out, StringBuilder err, Hosts hosts, Bundled bundled, String... args) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        int code = Cli.run(args, new PrintStream(o, true, StandardCharsets.UTF_8), new PrintStream(e, true, StandardCharsets.UTF_8), hosts,
                bundled);
        out.append(o.toString(StandardCharsets.UTF_8));
        err.append(e.toString(StandardCharsets.UTF_8));
        return code;
    }

    static void metaTests() throws Exception {
        Meta m = Meta.parse(metaJson());
        MixinTestSupport.eq("all versions parsed", 3, m.all().size());
        MixinTestSupport.eq("stable list hides prereleases", List.of("1.1.0", "1.0.0"), m.list(false).stream().map(Meta.Entry::version).toList());
        MixinTestSupport.eq("prerelease list shows all", 3, m.list(true).size());
        MixinTestSupport.eq("preferred is latest release", "1.1.0", m.preferred(false).version());
        MixinTestSupport.eq("preferred keeps release even with prereleases shown", "1.1.0", m.preferred(true).version());
        MixinTestSupport.eq("find by version", List.of("26.3", "26.2"), m.find("1.1.0").minecraft());
        MixinTestSupport.check("find unknown is null", m.find("9.9.9") == null);
        MixinTestSupport.check("prerelease flag", m.find("1.2.0-rc1").prerelease() && !m.find("1.0.0").prerelease());
        MixinTestSupport.eq("artifact sha256 read", hex("SHA-256", clientJar("1.1.0")), m.find("1.1.0").client().sha256());
        MixinTestSupport.eq("versions url", "https://vellummc.github.io/meta/v1/versions.json", Meta.versionsUrl(null));
        MixinTestSupport.eq("versions url trims slash", "http://h/x/v1/versions.json", Meta.versionsUrl("http://h/x/"));

        Meta empty = Meta.parse("{\"formatVersion\":1,\"latest\":{\"release\":null,\"prerelease\":null},\"versions\":[]}");
        MixinTestSupport.check("empty list has no preferred", empty.preferred(true) == null);
        Meta onlyPre = Meta.parse("{\"formatVersion\":1,\"latest\":{\"release\":null,\"prerelease\":\"1.2.0-rc1\"},\"versions\":["
                + entry("1.2.0-rc1", "prerelease", "2026-03-01T00:00:00+00:00", "\"26.3\"") + "]}");
        MixinTestSupport.check("no stable means no default unless prereleases shown", onlyPre.preferred(false) == null
                && onlyPre.preferred(true).version().equals("1.2.0-rc1"));

        String[][] bad = {
            {"\"formatVersion\":1", "\"formatVersion\":2"},
            {"\"version\":\"1.0.0\"", "\"version\":\"../1.0.0\""},
            {"\"minecraft\":[\"26.2\"]", "\"minecraft\":[]"},
            {"\"minecraft\":[\"26.2\"]", "\"minecraft\":[\"a/b\"]"},
            {"\"size\":", "\"sizeX\":"},
            {"\"sha256\":\"" + hex("SHA-256", clientJar("1.0.0")) + "\"", "\"sha256\":\"zz\""},
            {"\"name\":\"vellum-client-1.0.0.jar\"", "\"name\":\"../evil.jar\""},
        };
        for (String[] r : bad) {
            Throwable[] t = thrown(() -> Meta.parse(badMeta(r[0], r[1])));
            fails("bad metadata refused: " + r[1], t, null);
        }
        fails("not json refused", thrown(() -> Meta.parse("{nope")), "not valid JSON");

        served.put("meta/v1/versions.json", b(metaJson()));
        Meta fetched = Meta.fetch(LOCAL, base + "/meta", AGENT);
        MixinTestSupport.eq("fetch over http with a local policy", 3, fetched.all().size());
        Path mf = fresh("metafile");
        Files.createDirectories(mf.resolve("v1"));
        Files.writeString(mf.resolve("v1/versions.json"), metaJson());
        MixinTestSupport.eq("file override fetch", 3, Meta.fetch(LOCAL, mf.toUri().toString(), AGENT).all().size());
        fails("file address refused by the standard policy", thrown(() -> Meta.fetch(Hosts.standard(), mf.toUri().toString(), AGENT)), "https");
        fails("http refused by the standard policy", thrown(() -> Meta.fetch(Hosts.standard(), base + "/meta", AGENT)), "https");
        fails("missing list reported", thrown(() -> Meta.fetch(LOCAL, base + "/nowhere", AGENT)), "404");
    }

    static void hostTests() throws Exception {
        Hosts h = Hosts.standard();
        for (String ok : new String[]{"https://github.com/VellumMC/Vellum/releases/download/1/a.jar", "https://objects.githubusercontent.com/x",
            "https://release-assets.githubusercontent.com/x"}) {
            MixinTestSupport.check("vellum host allowed " + ok, h.check(Hosts.Kind.VELLUM, ok) != null);
        }
        MixinTestSupport.check("meta host allowed", h.check(Hosts.Kind.META, "https://vellummc.github.io/meta/v1/versions.json") != null);
        for (String ok : new String[]{"https://piston-meta.mojang.com/a", "https://piston-data.mojang.com/a", "https://launchermeta.mojang.com/a"}) {
            MixinTestSupport.check("mojang host allowed " + ok, h.check(Hosts.Kind.MOJANG, ok) != null);
        }
        String[][] refused = {
            {"VELLUM", "http://github.com/a.jar"}, {"VELLUM", "https://evil.example/a.jar"}, {"VELLUM", "https://piston-data.mojang.com/a"},
            {"MOJANG", "https://github.com/a"}, {"MOJANG", "http://piston-meta.mojang.com/a"}, {"META", "https://github.com/a"},
            {"VELLUM", "https://user:pw@github.com/a"}, {"VELLUM", "file:///etc/passwd"}, {"MOJANG", "https://github.com.evil.example/a"},
        };
        for (String[] r : refused) {
            Throwable[] t = thrown(() -> h.check(Hosts.Kind.valueOf(r[0]), r[1]));
            fails("refused " + r[0] + " " + r[1], t, null);
        }
        fails("redirect to another host refused", thrown(() -> h.checkRedirect(Hosts.Kind.VELLUM, "https://evil.example/x")), "not allowed");
        MixinTestSupport.check("redirect to the github asset host allowed", h.checkRedirect(Hosts.Kind.VELLUM,
                "https://release-assets.githubusercontent.com/x") != null);

        Path dest = fresh("dl").resolve("a.jar");
        fails("download from a disallowed host refused", thrown(() -> JarSource.remote(new Artifact("a.jar", "https://evil.example/a.jar", "0".repeat(40),
                "0".repeat(64), 5)).writeTo(dest, h, AGENT, Progress.NONE)), "not allowed");
        MixinTestSupport.check("nothing written by the refused download", files(dest.getParent()).isEmpty());

        String prevMeta = System.getProperty("vellum.meta");
        String prevMojang = System.getProperty("vellum.mojang.manifest");
        try {
            System.setProperty("vellum.meta", mf().toUri().toString());
            MixinTestSupport.check("override opens file addresses", Hosts.fromEnvironment().check(Hosts.Kind.META, mf().toUri() + "v1/versions.json") != null);
            MixinTestSupport.eq("override read", mf().toUri().toString(), Meta.base());
            System.clearProperty("vellum.meta");
            fails("no override means no file addresses", thrown(() -> Hosts.fromEnvironment().check(Hosts.Kind.META, "file:///tmp/x")), null);
            System.setProperty("vellum.mojang.manifest", base + "/mojang/manifest.json");
            MixinTestSupport.check("mojang override allows the local host", Hosts.fromEnvironment().check(Hosts.Kind.MOJANG, base + "/mojang/x") != null);
            fails("mojang override does not open other hosts", thrown(() -> Hosts.fromEnvironment().check(Hosts.Kind.MOJANG, "https://evil.example/x")), null);
        } finally {
            restore("vellum.meta", prevMeta);
            restore("vellum.mojang.manifest", prevMojang);
        }
    }

    static Path mfDir;

    static Path mf() throws IOException {
        if (mfDir == null) {
            mfDir = fresh("mfx");
        }
        return mfDir;
    }

    static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    static void downloadTests() throws Exception {
        Pick p = pick("2.0.0", "26.3", false);
        Path d = fresh("dl");
        Path dest = d.resolve("lib/x.jar");
        p.client().writeTo(dest, LOCAL, AGENT, Progress.NONE);
        MixinTestSupport.check("good download written", Files.isRegularFile(dest) && read(dest).equals(new String(clientJar("2.0.0"), StandardCharsets.UTF_8)));
        MixinTestSupport.eq("no temp files left after success", List.of("lib/x.jar"), files(d));

        Artifact a = p.client().artifact();
        Path d2 = fresh("dl");
        JarSource wrongHash = JarSource.remote(new Artifact(a.name(), a.url(), a.sha1(), "0".repeat(64), a.size()));
        fails("sha256 mismatch rejected", thrown(() -> wrongHash.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "SHA-256");
        MixinTestSupport.check("nothing left after a sha256 mismatch", files(d2).isEmpty());
        JarSource wrongSha1 = JarSource.remote(new Artifact(a.name(), a.url(), "0".repeat(40), a.sha256(), a.size()));
        fails("sha1 mismatch rejected", thrown(() -> wrongSha1.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "SHA-1");
        MixinTestSupport.check("nothing left after a sha1 mismatch", files(d2).isEmpty());
        JarSource small = JarSource.remote(new Artifact(a.name(), a.url(), a.sha1(), a.sha256(), a.size() - 10));
        fails("body larger than the declared size rejected", thrown(() -> small.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "larger");
        MixinTestSupport.check("nothing left after the size cap", files(d2).isEmpty());
        JarSource big = JarSource.remote(new Artifact(a.name(), a.url(), a.sha1(), a.sha256(), a.size() + 10));
        fails("body smaller than the declared size rejected", thrown(() -> big.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "wrong size");
        MixinTestSupport.check("nothing left after a short body", files(d2).isEmpty());
        JarSource missing = JarSource.remote(new Artifact(a.name(), base + "/f/none.jar", a.sha1(), a.sha256(), a.size()));
        fails("404 rejected", thrown(() -> missing.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "404");
        MixinTestSupport.check("nothing left after a 404", files(d2).isEmpty());

        Files.writeString(d2.resolve("x.jar"), "old");
        fails("replace with a bad file rejected", thrown(() -> wrongHash.writeTo(d2.resolve("x.jar"), LOCAL, AGENT, Progress.NONE)), "SHA-256");
        MixinTestSupport.eq("existing file kept after a failed replace", List.of("x.jar"), files(d2));
        MixinTestSupport.eq("existing content kept", "old", read(d2.resolve("x.jar")));
    }

    static void officialTests() throws Exception {
        Pick p = pick("1.1.0", "26.3,26.2", false);
        Path g = gameDir(true, "26.3", profiles());
        String original = read(g.resolve("launcher_profiles.json"));
        Report r = OfficialInstall.install(LOCAL, AGENT, p, "26.3", g, Progress.NONE);
        String id = "vellum-1.1.0-26.3";
        Path verFile = g.resolve("versions").resolve(id).resolve(id + ".json");
        MixinTestSupport.check("version file written", Files.isRegularFile(verFile));
        Map<String, Object> v = json(verFile);
        MixinTestSupport.eq("version id", id, v.get("id"));
        MixinTestSupport.eq("inheritsFrom", "26.3", v.get("inheritsFrom"));
        MixinTestSupport.eq("mainClass", "vellum.launch.ClientMain", v.get("mainClass"));
        MixinTestSupport.eq("jvm args", List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED"),
                obj(v.get("arguments")).get("jvm"));
        MixinTestSupport.eq("one library", 1, arr(v.get("libraries")).size());
        Map<String, Object> lib = obj(arr(v.get("libraries")).get(0));
        Map<String, Object> art = obj(obj(lib.get("downloads")).get("artifact"));
        MixinTestSupport.eq("library name", "net.vellum:vellum-client:1.1.0", lib.get("name"));
        MixinTestSupport.eq("library path", "net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar", art.get("path"));
        MixinTestSupport.eq("library url", base + "/f/vellum-client-1.1.0.jar", art.get("url"));
        MixinTestSupport.eq("library sha1", hex("SHA-1", clientJar("1.1.0")), art.get("sha1"));
        MixinTestSupport.eq("library size", (long) clientJar("1.1.0").length, art.get("size"));
        Path jar = g.resolve("libraries/net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar");
        MixinTestSupport.check("jar copied to libraries", Files.isRegularFile(jar) && hex("SHA-1", Files.readAllBytes(jar)).equals(art.get("sha1")));
        Map<String, Object> top = json(g.resolve("launcher_profiles.json"));
        Map<String, Object> profs = obj(top.get("profiles"));
        Map<String, Object> mine = null;
        for (Object o : profs.values()) {
            if ("Vellum".equals(obj(o).get("name"))) {
                mine = obj(o);
            }
        }
        MixinTestSupport.check("profile added", mine != null && id.equals(mine.get("lastVersionId")) && "custom".equals(mine.get("type")));
        MixinTestSupport.eq("other profile preserved", "{name=Other, lastVersionId=1.20, type=custom, javaArgs=-Xmx3G}", String.valueOf(profs.get("abc123")));
        MixinTestSupport.eq("builtin profile preserved", "{type=latest-release, lastVersionId=latest-release}", String.valueOf(profs.get("latest-release")));
        MixinTestSupport.eq("settings preserved", "{enableSnapshots=true, crashAssistance=false}", String.valueOf(top.get("settings")));
        MixinTestSupport.eq("other top level keys preserved", "tok", top.get("clientToken"));
        MixinTestSupport.eq("version preserved", 3L, top.get("version"));
        List<Path> backups = OfficialInstall.backups(g);
        MixinTestSupport.check("one backup made with the old content", backups.size() == 1 && read(backups.get(0)).equals(original));
        MixinTestSupport.check("no vanilla warning when the version exists", r.warnings().isEmpty());
        MixinTestSupport.check("report names the files", r.text().contains(verFile.toString()) && r.text().contains(jar.toString()));

        String afterFirst = read(g.resolve("launcher_profiles.json"));
        String verFirst = read(verFile);
        Report r2 = OfficialInstall.install(LOCAL, AGENT, p, "26.3", g, Progress.NONE);
        MixinTestSupport.eq("re-run keeps profiles identical", afterFirst, read(g.resolve("launcher_profiles.json")));
        MixinTestSupport.eq("re-run keeps the version file identical", verFirst, read(verFile));
        MixinTestSupport.eq("re-run makes no new backup", 1, OfficialInstall.backups(g).size());
        MixinTestSupport.eq("re-run writes nothing", 0, r2.written().size());
        MixinTestSupport.eq("still one Vellum profile", 3, obj(json(g.resolve("launcher_profiles.json")).get("profiles")).size());

        Pick p2 = pick("1.0.0", "26.2", false);
        Report r3 = OfficialInstall.install(LOCAL, AGENT, p2, "26.2", g, Progress.NONE);
        Map<String, Object> profs3 = obj(json(g.resolve("launcher_profiles.json")).get("profiles"));
        MixinTestSupport.eq("profile replaced not duplicated", 3, profs3.size());
        MixinTestSupport.eq("profile points at the new version", "vellum-1.0.0-26.2", obj(profs3.get("vellum")).get("lastVersionId"));
        MixinTestSupport.check("missing vanilla version warned", r3.warnings().size() == 1 && r3.warnings().get(0).contains("26.2"));
        MixinTestSupport.check("install still done without vanilla", Files.isRegularFile(g.resolve("versions/vellum-1.0.0-26.2/vellum-1.0.0-26.2.json")));
        MixinTestSupport.check("old version file kept", Files.isRegularFile(verFile));

        Path bad = gameDir(true, "26.3", "{ this is not json");
        String badText = read(bad.resolve("launcher_profiles.json"));
        fails("invalid profiles json refused", thrown(() -> OfficialInstall.install(LOCAL, AGENT, p, "26.3", bad, Progress.NONE)), "not valid JSON");
        MixinTestSupport.eq("invalid profiles file untouched", badText, read(bad.resolve("launcher_profiles.json")));
        MixinTestSupport.check("nothing else created for invalid profiles", files(bad).equals(List.of("launcher_profiles.json", "versions/26.3/26.3.json")));
        Path arrayRoot = gameDir(true, "26.3", "[1,2]");
        fails("non object profiles refused", thrown(() -> OfficialInstall.install(LOCAL, AGENT, p, "26.3", arrayRoot, Progress.NONE)), "not valid JSON");
        Path oddProfiles = gameDir(true, "26.3", "{\"profiles\": 5}");
        fails("odd profiles entry refused", thrown(() -> OfficialInstall.install(LOCAL, AGENT, p, "26.3", oddProfiles, Progress.NONE)), "profiles");
        MixinTestSupport.eq("odd profiles untouched", "{\"profiles\": 5}", read(oddProfiles.resolve("launcher_profiles.json")));

        Path fresh = fresh("emptymc");
        Report r4 = OfficialInstall.install(LOCAL, AGENT, p, "26.3", fresh.resolve("never/launched"), Progress.NONE);
        Map<String, Object> created = json(fresh.resolve("never/launched/launcher_profiles.json"));
        MixinTestSupport.check("profiles created when missing", obj(created.get("profiles")).size() == 1 && r4.warnings().size() == 1);
        MixinTestSupport.eq("no backup for a new file", 0, OfficialInstall.backups(fresh.resolve("never/launched")).size());

        fails("unsupported minecraft refused", thrown(() -> OfficialInstall.install(LOCAL, AGENT, p, "1.0", fresh("m"), Progress.NONE)), "supports");

        Pick broken = new Pick("1.1.0", "release", List.of("26.3"), JarSource.remote(new Artifact("vellum-client-1.1.0.jar", base + "/f/vellum-client-1.1.0.jar",
                "0".repeat(40), "0".repeat(64), p.client().artifact().size())), p.server(), false);
        Path g2 = gameDir(true, "26.3", profiles());
        fails("bad jar aborts the install", thrown(() -> OfficialInstall.install(LOCAL, AGENT, broken, "26.3", g2, Progress.NONE)), "SHA-256");
        MixinTestSupport.eq("a failed jar leaves the profiles alone", profiles(), read(g2.resolve("launcher_profiles.json")));
        MixinTestSupport.check("a failed jar leaves no version", !Files.exists(g2.resolve("versions/vellum-1.1.0-26.3")) && OfficialInstall.backups(g2).isEmpty());
    }

    static void prismTests() throws Exception {
        Pick p = pick("1.1.0", "26.3,26.2", false);
        Path out = fresh("prism");
        Report r = PrismExport.export(LOCAL, AGENT, p, "26.3", out, Progress.NONE);
        MixinTestSupport.eq("prism files", List.of("net.vellum.json", "vellum-client-1.1.0.jar"), files(out));
        Map<String, Object> c = json(out.resolve("net.vellum.json"));
        MixinTestSupport.eq("uid", "net.vellum", c.get("uid"));
        MixinTestSupport.eq("name", "Vellum", c.get("name"));
        MixinTestSupport.eq("component version", "1.1.0", c.get("version"));
        MixinTestSupport.eq("formatVersion", 1L, c.get("formatVersion"));
        MixinTestSupport.eq("order", 10L, c.get("order"));
        MixinTestSupport.eq("mcVersion", "26.3", c.get("mcVersion"));
        MixinTestSupport.eq("mainClass", "vellum.launch.ClientMain", c.get("mainClass"));
        MixinTestSupport.eq("+jvmArgs", List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED"), c.get("+jvmArgs"));
        Map<String, Object> lib = obj(arr(c.get("libraries")).get(0));
        MixinTestSupport.eq("library name", "net.vellum:vellum-client:1.1.0", lib.get("name"));
        MixinTestSupport.eq("MMC-hint", "local", lib.get("MMC-hint"));
        MixinTestSupport.eq("MMC-filename", "vellum-client-1.1.0.jar", lib.get("MMC-filename"));
        Map<String, Object> art = obj(obj(lib.get("downloads")).get("artifact"));
        MixinTestSupport.eq("artifact sha1", hex("SHA-1", clientJar("1.1.0")), art.get("sha1"));
        MixinTestSupport.eq("artifact path", "net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar", art.get("path"));
        MixinTestSupport.check("exported jar verified", hex("SHA-256", Files.readAllBytes(out.resolve("vellum-client-1.1.0.jar"))).equals(p.client().artifact().sha256()));
        MixinTestSupport.check("import steps shown", r.text().contains("Import Components") && r.text().contains("libraries folder")
                && r.text().contains(out.resolve("net.vellum.json").toString()));
        Report again = PrismExport.export(LOCAL, AGENT, p, "26.3", out, Progress.NONE);
        MixinTestSupport.check("export is repeatable", again.written().size() == 1 && files(out).size() == 2);
    }

    static void mojangFixtures(byte[] jar, String sha1Override) throws Exception {
        String sha1 = sha1Override != null ? sha1Override : hex("SHA-1", jar);
        served.put("mojang/server.jar", jar);
        served.put("mojang/v/26.3.json", b("{\"id\":\"26.3\",\"downloads\":{\"server\":{\"url\":\"" + base + "/mojang/server.jar\",\"sha1\":\"" + sha1
                + "\",\"size\":" + jar.length + "}}}"));
        served.put("mojang/v/26.1.json", b("{\"id\":\"26.1\",\"downloads\":{\"client\":{\"url\":\"x\",\"sha1\":\"" + "0".repeat(40) + "\",\"size\":1}}}"));
        served.put("mojang/manifest.json", b("{\"latest\":{},\"versions\":[{\"id\":\"26.3\",\"url\":\"" + base + "/mojang/v/26.3.json\"},{\"id\":\"26.1\",\"url\":\""
                + base + "/mojang/v/26.1.json\"}]}"));
    }

    static void serverTests() throws Exception {
        Pick p = pick("1.1.0", "26.3,26.2,26.1", false);
        byte[] official = b("official-server-" + "z".repeat(100));
        mojangFixtures(official, null);
        String prev = System.getProperty("vellum.mojang.manifest");
        System.setProperty("vellum.mojang.manifest", base + "/mojang/manifest.json");
        try {
            Path d = fresh("srv");
            Report r = ServerInstall.install(LOCAL, AGENT, p, "26.3", d, false, false, Progress.NONE);
            MixinTestSupport.eq("server files without eula or download", List.of("start.bat", "start.sh", "vellum-server.jar"), files(d));
            MixinTestSupport.eq("server jar content", new String(serverJar("1.1.0"), StandardCharsets.UTF_8), read(d.resolve("vellum-server.jar")));
            String sh = read(d.resolve("start.sh"));
            MixinTestSupport.check("start.sh runs the server", sh.startsWith("#!/bin/sh\n") && sh.contains("java -Xmx2G -jar vellum-server.jar --nogui"));
            String bat = read(d.resolve("start.bat"));
            MixinTestSupport.check("start.bat runs the server", bat.contains("java -Xmx2G -jar vellum-server.jar --nogui") && bat.contains("\r\n"));
            MixinTestSupport.check("start.sh is executable", Files.isExecutable(d.resolve("start.sh")));
            MixinTestSupport.check("written files are readable by others", Files.isReadable(d.resolve("vellum-server.jar")) && !Files.getPosixFilePermissions(d.resolve("vellum-server.jar")).isEmpty() && Files.getPosixFilePermissions(d.resolve("vellum-server.jar")).contains(java.nio.file.attribute.PosixFilePermission.OTHERS_READ));
            MixinTestSupport.check("report says server.jar and eula are missing", r.text().contains("No server.jar") && r.text().contains("eula.txt was not written"));
            MixinTestSupport.check("hasOfficialJar false", !ServerInstall.hasOfficialJar(d));

            Path pre = fresh("srv");
            Files.writeString(pre.resolve("server.jar"), "mine");
            Files.writeString(pre.resolve("eula.txt"), "eula=false\n");
            Files.writeString(pre.resolve("start.sh"), "custom sh");
            Files.writeString(pre.resolve("start.bat"), "custom bat");
            Files.writeString(pre.resolve("server.properties"), "motd=hi\n");
            Report r2 = ServerInstall.install(LOCAL, AGENT, p, "26.3", pre, true, true, Progress.NONE);
            MixinTestSupport.eq("existing server.jar untouched", "mine", read(pre.resolve("server.jar")));
            MixinTestSupport.eq("existing eula untouched even when accepted", "eula=false\n", read(pre.resolve("eula.txt")));
            MixinTestSupport.eq("existing start.sh untouched", "custom sh", read(pre.resolve("start.sh")));
            MixinTestSupport.eq("existing start.bat untouched", "custom bat", read(pre.resolve("start.bat")));
            MixinTestSupport.eq("existing server.properties untouched", "motd=hi\n", read(pre.resolve("server.properties")));
            MixinTestSupport.check("skips are reported", r2.text().contains("server.jar already exists") && r2.text().contains("eula.txt already exists")
                    && r2.text().contains("start.sh already exists") && r2.text().contains("start.bat already exists")
                    && r2.text().contains("server.properties already exists"));
            MixinTestSupport.eq("only the vellum jar written", 1, r2.written().size());
            Report r2b = ServerInstall.install(LOCAL, AGENT, p, "26.3", pre, false, false, Progress.NONE);
            MixinTestSupport.check("same vellum jar is skipped", r2b.written().isEmpty() && r2b.text().contains("already this version"));
            Files.writeString(pre.resolve("vellum-server.jar"), "older");
            Report r2c = ServerInstall.install(LOCAL, AGENT, p, "26.3", pre, false, false, Progress.NONE);
            MixinTestSupport.check("older vellum jar replaced and said so", r2c.text().contains("replaced")
                    && read(pre.resolve("vellum-server.jar")).startsWith("server-jar-1.1.0"));

            Path acc = fresh("srv");
            ServerInstall.install(LOCAL, AGENT, p, "26.3", acc, false, true, Progress.NONE);
            String eula = read(acc.resolve("eula.txt"));
            MixinTestSupport.check("eula written when accepted", eula.contains("eula=true") && eula.contains("https://www.minecraft.net/en-us/eula"));
            MixinTestSupport.check("no server download without being asked", !Files.exists(acc.resolve("server.jar")));

            Path dl = fresh("srv");
            Report r3 = ServerInstall.install(LOCAL, AGENT, p, "26.3", dl, true, true, Progress.NONE);
            MixinTestSupport.eq("server.jar downloaded from the fake manifest", new String(official, StandardCharsets.UTF_8), read(dl.resolve("server.jar")));
            MixinTestSupport.check("download reported", r3.text().contains("server.jar from Mojang"));
            MixinTestSupport.eq("full set", List.of("eula.txt", "server.jar", "start.bat", "start.sh", "vellum-server.jar"), files(dl));

            Path noEula = fresh("srv");
            fails("download without the eula refused", thrown(() -> ServerInstall.install(LOCAL, AGENT, p, "26.3", noEula, true, false, Progress.NONE)), "EULA");
            MixinTestSupport.check("nothing written when the eula is missing", files(noEula).isEmpty());

            mojangFixtures(official, "0".repeat(40));
            Path badHash = fresh("srv");
            fails("server jar with a wrong sha1 rejected", thrown(() -> ServerInstall.install(LOCAL, AGENT, p, "26.3", badHash, true, true, Progress.NONE)), "SHA-1");
            MixinTestSupport.check("no server.jar left after a mismatch", !Files.exists(badHash.resolve("server.jar"))
                    && files(badHash).stream().noneMatch(f -> f.contains(".part")));
            mojangFixtures(official, null);
            Path unknown = fresh("srv");
            fails("unknown Minecraft version reported", thrown(() -> ServerInstall.install(LOCAL, AGENT, p, "26.2", unknown, true, true, Progress.NONE)),
                    "does not list");
            Path noServer = fresh("srv");
            fails("version without a server download reported", thrown(() -> ServerInstall.install(LOCAL, AGENT, p, "26.1", noServer, true, true, Progress.NONE)),
                    "no server download");
            Path wrongHost = fresh("srv");
            fails("manifest download restricted by the host policy", thrown(() -> ServerInstall.install(Hosts.standard(), AGENT, p, "26.3", wrongHost, true, true, Progress.NONE)),
                    null);
        } finally {
            restore("vellum.mojang.manifest", prev);
        }
    }

    static void bundledTests() throws Exception {
        Bundled bd = bundled("0.0.1-test", "26.3");
        Pick p = bd.pick(null);
        MixinTestSupport.check("bundled pick is flagged", p.bundled() && p.prerelease() && p.client().bundled());
        MixinTestSupport.eq("bundled label", "0.0.1-test (bundled) (prerelease)", p.label());
        MixinTestSupport.eq("bundled client sha1", hex("SHA-1", clientJar("0.0.1-test")), p.client().artifact().sha1());
        MixinTestSupport.eq("bundled client name", "vellum-client-0.0.1-test.jar", p.client().artifact().name());
        Path g = gameDir(true, "26.3", profiles());
        OfficialInstall.install(NOTHING, AGENT, p, "26.3", g, Progress.NONE);
        MixinTestSupport.check("bundled client installs with no network allowed", Files.isRegularFile(
                g.resolve("libraries/net/vellum/vellum-client/0.0.1-test/vellum-client-0.0.1-test.jar")));
        Path s = fresh("srv");
        ServerInstall.install(NOTHING, AGENT, p, "26.3", s, false, false, Progress.NONE);
        MixinTestSupport.eq("bundled server installs offline", new String(serverJar("0.0.1-test"), StandardCharsets.UTF_8), read(s.resolve("vellum-server.jar")));
        Path pr = fresh("prism");
        PrismExport.export(NOTHING, AGENT, p, "26.3", pr, Progress.NONE);
        MixinTestSupport.eq("bundled prism export offline", 2, files(pr).size());

        Path res = fresh("res");
        Files.createDirectories(res.resolve("bundled"));
        Files.write(res.resolve("bundled/vellum-client.jar"), clientJar("7.0.0"));
        Files.write(res.resolve("bundled/vellum-server.jar"), serverJar("7.0.0"));
        Files.writeString(res.resolve("bundled/info.properties"), "version=7.0.0\nminecraft=26.3, 26.2\n");
        try (URLClassLoader cl = new URLClassLoader(new URL[]{res.toUri().toURL()}, null)) {
            Bundled fromRes = Bundled.fromResources(cl);
            MixinTestSupport.check("bundled read from resources", fromRes != null && fromRes.version().equals("7.0.0")
                    && fromRes.minecraft().equals(List.of("26.3", "26.2")));
            Pick rp = fromRes.pick(null);
            Path out = fresh("srv");
            ServerInstall.install(NOTHING, AGENT, rp, "26.2", out, false, false, Progress.NONE);
            MixinTestSupport.eq("resource jar installed", new String(serverJar("7.0.0"), StandardCharsets.UTF_8), read(out.resolve("vellum-server.jar")));
        }
        Files.delete(res.resolve("bundled/vellum-server.jar"));
        try (URLClassLoader cl = new URLClassLoader(new URL[]{res.toUri().toURL()}, null)) {
            MixinTestSupport.check("incomplete bundle ignored", Bundled.fromResources(cl) == null);
        }
        try (URLClassLoader cl = new URLClassLoader(new URL[]{fresh("none").toUri().toURL()}, null)) {
            MixinTestSupport.check("no bundle means null", Bundled.fromResources(cl) == null);
        }
        fails("unsafe bundled version refused", thrown(() -> bundled("../x", "26.3")), "not usable");

        Meta m = Meta.parse(metaJson());
        Catalog online = new Catalog(null, m);
        MixinTestSupport.eq("catalog stable list", List.of("1.1.0", "1.0.0"), online.picks(false).stream().map(Pick::version).toList());
        MixinTestSupport.eq("catalog all list", 3, online.picks(true).size());
        MixinTestSupport.eq("catalog default without bundle", "1.1.0", online.preferred(false).version());
        Catalog both = new Catalog(p, m);
        MixinTestSupport.eq("bundled listed first and always", "0.0.1-test", both.picks(false).get(0).version());
        MixinTestSupport.eq("bundled is the default", "0.0.1-test", both.preferred(false).version());
        MixinTestSupport.eq("other versions listed too", 3, both.picks(false).size());
        MixinTestSupport.check("find picks an online version", !both.find("1.0.0").bundled() && both.find("nope") == null);

        served.put("meta/v1/versions.json", b(metaJson()));
        Bundled same = bundled("1.1.0", "26.3");
        String prevMeta = System.getProperty("vellum.meta");
        System.setProperty("vellum.meta", base + "/meta");
        Catalog merged;
        try {
            merged = Catalog.load(LOCAL, same, false, AGENT, x -> {
            });
        } finally {
            restore("vellum.meta", prevMeta);
        }
        MixinTestSupport.check("same version appears once and is bundled", merged.picks(false).stream().filter(q -> q.version().equals("1.1.0")).count() == 1
                && merged.find("1.1.0").bundled());
        MixinTestSupport.eq("bundled entry takes the published url", base + "/f/vellum-client-1.1.0.jar", merged.find("1.1.0").client().artifact().url());
        MixinTestSupport.check("bundled url falls back to the release page", p.client().artifact().url()
                .equals("https://github.com/VellumMC/Vellum/releases/download/0.0.1-test/vellum-client-0.0.1-test.jar"));

        List<String> notes = new ArrayList<>();
        Catalog offline = Catalog.load(NOTHING, bd, true, AGENT, notes::add);
        MixinTestSupport.check("offline catalog is the bundle alone", offline.picks(true).size() == 1 && notes.isEmpty());
        fails("offline without a bundle refused", thrown(() -> Catalog.load(NOTHING, null, true, AGENT, x -> {
        })), "no bundled");
        System.setProperty("vellum.meta", base + "/nowhere");
        Catalog fallback;
        try {
            fallback = Catalog.load(LOCAL, bd, false, AGENT, notes::add);
        } finally {
            restore("vellum.meta", prevMeta);
        }
        MixinTestSupport.check("unreachable list falls back to the bundle with a note", fallback.picks(true).size() == 1 && notes.size() == 1);
        System.setProperty("vellum.meta", base + "/nowhere");
        try {
            fails("unreachable list without a bundle is an error", thrown(() -> Catalog.load(LOCAL, null, false, AGENT, x -> {
            })), "version list");
        } finally {
            restore("vellum.meta", prevMeta);
        }
    }

    static void cliTests() throws Exception {
        Bundled bd = bundled("0.0.1-test", "26.3");
        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        MixinTestSupport.eq("list exit code", 0, cli(out, err, NOTHING, bd, "--list", "--offline"));
        MixinTestSupport.check("list shows the bundled version", out.toString().contains("0.0.1-test") && out.toString().contains("bundled")
                && out.toString().contains("26.3"));

        Path g = gameDir(true, "26.3", profiles());
        out.setLength(0);
        err.setLength(0);
        MixinTestSupport.eq("client-official exit code", 0, cli(out, err, NOTHING, bd, "--cli", "client-official", "--mc", "26.3", "--dir", g.toString(), "--offline"));
        MixinTestSupport.check("client-official wrote the version", Files.isRegularFile(g.resolve("versions/vellum-0.0.1-test-26.3/vellum-0.0.1-test-26.3.json")));
        MixinTestSupport.check("output names the files", out.toString().contains("vellum-0.0.1-test-26.3.json") && out.toString().contains("Done"));
        MixinTestSupport.eq("re-run exit code", 0, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-official", "--mc", "26.3", "--dir", g.toString(), "--offline"));
        MixinTestSupport.eq("re-run made no extra backup", 1, OfficialInstall.backups(g).size());

        Path badDir = gameDir(true, "26.3", "nope");
        err.setLength(0);
        MixinTestSupport.eq("invalid profiles exit code", 1, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-official", "--mc", "26.3", "--dir", badDir.toString()));
        MixinTestSupport.check("invalid profiles message", err.toString().contains("not valid JSON") && err.toString().contains("Error:"));
        err.setLength(0);
        MixinTestSupport.eq("wrong Minecraft version exit code", 1, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-official", "--mc", "1.0", "--dir", g.toString()));
        MixinTestSupport.check("wrong Minecraft message lists the supported one", err.toString().contains("26.3"));
        err.setLength(0);
        MixinTestSupport.eq("unknown vellum version exit code", 1, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-official", "--version", "9.9.9", "--offline", "--dir", g.toString()));
        MixinTestSupport.check("unknown version message", err.toString().contains("9.9.9"));

        Path pr = fresh("prism");
        MixinTestSupport.eq("client-prism exit code", 0, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-prism", "--out", pr.toString(), "--offline"));
        MixinTestSupport.eq("client-prism files", List.of("net.vellum.json", "vellum-client-0.0.1-test.jar"), files(pr));
        MixinTestSupport.eq("client-prism without --out", 2, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "client-prism", "--offline"));

        Path srv = fresh("srv");
        MixinTestSupport.eq("server exit code", 0, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "server", "--dir", srv.toString(), "--offline"));
        MixinTestSupport.eq("server files", List.of("start.bat", "start.sh", "vellum-server.jar"), files(srv));
        err.setLength(0);
        Path srv2 = fresh("srv");
        MixinTestSupport.eq("download without eula exit code", 1, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "server", "--dir", srv2.toString(), "--download-server", "--offline"));
        MixinTestSupport.check("download without eula message", err.toString().contains("EULA") && files(srv2).isEmpty());
        MixinTestSupport.eq("server without --dir", 2, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "server", "--offline"));

        mojangFixtures(b("official-" + "q".repeat(50)), null);
        String prev = System.getProperty("vellum.mojang.manifest");
        System.setProperty("vellum.mojang.manifest", base + "/mojang/manifest.json");
        try {
            Path srv3 = fresh("srv");
            StringBuilder o3 = new StringBuilder();
            MixinTestSupport.eq("server download exit code", 0, cli(o3, err, LOCAL, bd, "--cli", "server", "--dir", srv3.toString(), "--download-server", "--accept-eula", "--offline"));
            MixinTestSupport.eq("server download files", List.of("eula.txt", "server.jar", "start.bat", "start.sh", "vellum-server.jar"), files(srv3));
        } finally {
            restore("vellum.mojang.manifest", prev);
        }

        err.setLength(0);
        MixinTestSupport.eq("unknown mode exit code", 2, cli(new StringBuilder(), err, NOTHING, bd, "--cli", "bogus", "--offline"));
        MixinTestSupport.eq("unknown flag exit code", 2, cli(new StringBuilder(), err, NOTHING, bd, "--wat"));
        MixinTestSupport.eq("missing value exit code", 2, cli(new StringBuilder(), err, NOTHING, bd, "--cli"));
        MixinTestSupport.eq("nothing to do exit code", 2, cli(new StringBuilder(), err, NOTHING, bd, "--offline"));
        MixinTestSupport.eq("help exit code", 0, cli(out, err, NOTHING, bd, "--help"));
        err.setLength(0);
        MixinTestSupport.eq("offline without bundle exit code", 1, cli(new StringBuilder(), err, NOTHING, null, "--list", "--offline"));
        MixinTestSupport.check("offline without bundle message", err.toString().contains("bundled"));
        MixinTestSupport.check("cli detection", Cli.wants(new String[]{"--cli", "server"}) && Cli.wants(new String[]{"--list"}) && !Cli.wants(new String[]{}));

        String prevMeta = System.getProperty("vellum.meta");
        System.setProperty("vellum.meta", base + "/meta");
        try {
            StringBuilder lo = new StringBuilder();
            MixinTestSupport.eq("online list exit code", 0, cli(lo, err, LOCAL, null, "--list", "--prereleases"));
            MixinTestSupport.check("online list shows versions", lo.toString().contains("1.1.0") && lo.toString().contains("1.2.0-rc1"));
            StringBuilder lo2 = new StringBuilder();
            cli(lo2, err, LOCAL, null, "--list");
            MixinTestSupport.check("online list hides prereleases", lo2.toString().contains("1.1.0") && !lo2.toString().contains("1.2.0-rc1"));
            Path g3 = gameDir(true, "26.2", null);
            MixinTestSupport.eq("online install of a chosen version", 0, cli(new StringBuilder(), err, LOCAL, null, "--cli", "client-official", "--mc", "26.2", "--version", "1.0.0", "--dir", g3.toString()));
            MixinTestSupport.check("online install wrote the chosen version", Files.isRegularFile(g3.resolve("versions/vellum-1.0.0-26.2/vellum-1.0.0-26.2.json")));
        } finally {
            restore("vellum.meta", prevMeta);
        }
    }

    static void miscTests() throws Exception {
        MixinTestSupport.eq("linux dir", Path.of("/home/u/.minecraft"), DefaultDirs.minecraft("Linux", "/home/u", null));
        Path flatHome = Files.createTempDirectory("flat");
        MixinTestSupport.eq("linux without flatpak", flatHome.resolve(".minecraft"), DefaultDirs.minecraft("Linux", flatHome.toString(), null));
        Files.createDirectories(flatHome.resolve(".var/app/com.mojang.Minecraft/.minecraft"));
        MixinTestSupport.eq("linux flatpak dir", flatHome.resolve(".var/app/com.mojang.Minecraft/.minecraft"), DefaultDirs.minecraft("Linux", flatHome.toString(), null));
        MixinTestSupport.eq("mac dir", Path.of("/Users/u/Library/Application Support/minecraft"), DefaultDirs.minecraft("Mac OS X", "/Users/u", null));
        MixinTestSupport.eq("windows dir", Path.of("C:\\Users\\u\\AppData\\Roaming", ".minecraft"), DefaultDirs.minecraft("Windows 11", "C:\\Users\\u", "C:\\Users\\u\\AppData\\Roaming"));
        Class<?> win = Class.forName("vellum.installer.ui.InstallerFrame", false, InstallerTest.class.getClassLoader());
        MixinTestSupport.check("frame class loads without a display", win != null);
        Class<?> main = Class.forName("vellum.installer.InstallerMain", false, InstallerTest.class.getClassLoader());
        MixinTestSupport.check("main class has main", main.getMethod("main", String[].class) != null);
        MixinTestSupport.check("usage text not empty", Cli.usage().contains("--cli client-official"));
    }

    static ThemeDetect.Runner fake(String out) {
        return c -> out;
    }

    static void themeTests() throws Exception {
        MixinTestSupport.check("mac dark", ThemeDetect.parseMac("Dark\n"));
        MixinTestSupport.check("mac light when the key is absent", !ThemeDetect.parseMac(null));
        String reg = "\nHKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize\n    AppsUseLightTheme    REG_DWORD    0x";
        MixinTestSupport.eq("windows dark", Boolean.TRUE, ThemeDetect.parseWindows(reg + "0\n"));
        MixinTestSupport.eq("windows light", Boolean.FALSE, ThemeDetect.parseWindows(reg + "1\n"));
        MixinTestSupport.check("windows garbage unknown", ThemeDetect.parseWindows("nothing") == null && ThemeDetect.parseWindows(null) == null);
        MixinTestSupport.eq("gnome dark", Boolean.TRUE, ThemeDetect.parseGnome("'prefer-dark'\n"));
        MixinTestSupport.eq("gnome light", Boolean.FALSE, ThemeDetect.parseGnome("'prefer-light'\n"));
        MixinTestSupport.check("gnome default unknown", ThemeDetect.parseGnome("'default'\n") == null && ThemeDetect.parseGnome(null) == null);
        MixinTestSupport.eq("kde dark", Boolean.TRUE, ThemeDetect.parseKde("BreezeDark\n"));
        MixinTestSupport.eq("kde light", Boolean.FALSE, ThemeDetect.parseKde("BreezeLight\n"));
        MixinTestSupport.check("kde empty unknown", ThemeDetect.parseKde("  \n") == null && ThemeDetect.parseKde(null) == null);

        List<List<String>> seen = new ArrayList<>();
        ThemeDetect.Runner rec = c -> {
            seen.add(List.of(c));
            return null;
        };
        ThemeDetect.detect("Mac OS X", rec);
        ThemeDetect.detect("Windows 11", rec);
        ThemeDetect.detect("Linux", rec);
        MixinTestSupport.eq("commands used", List.of(List.of("defaults", "read", "-g", "AppleInterfaceStyle"),
                List.of("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "AppsUseLightTheme"),
                List.of("gsettings", "get", "org.gnome.desktop.interface", "color-scheme"),
                List.of("kreadconfig6", "--group", "General", "--key", "ColorScheme")), seen);
        ThemeDetect.Runner kdeOnly = c -> c[0].equals("kreadconfig6") ? "BreezeLight" : "'default'";
        MixinTestSupport.eq("linux falls through to kde", Boolean.FALSE, ThemeDetect.detect("Linux", kdeOnly));
        MixinTestSupport.eq("linux gnome wins", Boolean.TRUE, ThemeDetect.detect("Linux", fake("'prefer-dark'")));
        MixinTestSupport.check("auto falls back to dark", ThemeDetect.dark("auto", "Linux", fake(null)));
        MixinTestSupport.check("auto follows a light system", !ThemeDetect.dark("auto", "Linux", fake("'prefer-light'")));
        MixinTestSupport.check("explicit dark ignores the system", ThemeDetect.dark("dark", "Linux", fake("'prefer-light'")));
        MixinTestSupport.check("explicit light ignores the system", !ThemeDetect.dark("LIGHT", "Linux", fake("'prefer-dark'")));
        MixinTestSupport.check("unknown mode behaves like auto", !ThemeDetect.dark("weird", "Linux", fake("'prefer-light'")));
        String prev = System.getProperty("vellum.theme");
        System.clearProperty("vellum.theme");
        MixinTestSupport.eq("default mode", "auto", ThemeDetect.mode());
        System.setProperty("vellum.theme", "light");
        MixinTestSupport.eq("mode from property", "light", ThemeDetect.mode());
        restore("vellum.theme", prev);
        MixinTestSupport.eq("dark background", "#14131C", Palette.hex(Palette.DARK.background));
        MixinTestSupport.eq("dark panel", "#1D1B29", Palette.hex(Palette.DARK.panel));
        MixinTestSupport.eq("dark line", "#2B2840", Palette.hex(Palette.DARK.line));
        MixinTestSupport.eq("dark text", "#E9E7F5", Palette.hex(Palette.DARK.text));
        MixinTestSupport.eq("dark muted", "#9A96B3", Palette.hex(Palette.DARK.muted));
        MixinTestSupport.eq("violet", "#8B6CFF", Palette.hex(Palette.DARK.violet));
        MixinTestSupport.eq("blue", "#38B6FF", Palette.hex(Palette.DARK.blue));
        MixinTestSupport.eq("light violet", "#6D4BE3", Palette.hex(Palette.LIGHT.violet));
        MixinTestSupport.eq("light blue", "#1B86D9", Palette.hex(Palette.LIGHT.blue));
        MixinTestSupport.eq("light gold", "#B35F00", Palette.hex(Palette.LIGHT.gold));
        MixinTestSupport.eq("light on accent", "#FFFFFF", Palette.hex(Palette.LIGHT.onAccent));
        MixinTestSupport.eq("gold", "#FFB94A", Palette.hex(Palette.DARK.gold));
        MixinTestSupport.eq("on accent", "#0F0E17", Palette.hex(Palette.DARK.onAccent));
        MixinTestSupport.eq("light background", "#F6F5FB", Palette.hex(Palette.LIGHT.background));
        MixinTestSupport.eq("light panel", "#FFFFFF", Palette.hex(Palette.LIGHT.panel));
        MixinTestSupport.eq("light line", "#DAD6EC", Palette.hex(Palette.LIGHT.line));
        MixinTestSupport.eq("light text", "#1B1830", Palette.hex(Palette.LIGHT.text));
        MixinTestSupport.eq("light muted", "#5E5A78", Palette.hex(Palette.LIGHT.muted));
        MixinTestSupport.check("palette picks by mode", Palette.of(true) == Palette.DARK && Palette.of(false) == Palette.LIGHT);
        MixinTestSupport.eq("mix halfway", "#808080", Palette.hex(Palette.mix(new java.awt.Color(0), new java.awt.Color(0xFFFFFF), 0.5)));
        Class<?> skin = Class.forName("vellum.installer.ui.Scene", false, InstallerTest.class.getClassLoader());
        MixinTestSupport.check("scene class loads without a display", skin != null);
    }

    public static void main(String[] args) throws Exception {
        tmp = Files.createTempDirectory("installer-test");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String name = ex.getRequestURI().getPath().substring(1);
            byte[] d = served.get(name);
            if (d == null) {
                ex.sendResponseHeaders(404, -1);
            } else {
                ex.sendResponseHeaders(200, d.length);
                ex.getResponseBody().write(d);
            }
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            MixinTestSupport.run("meta", () -> {
                metaTests();
                return null;
            });
            MixinTestSupport.run("hosts", () -> {
                hostTests();
                return null;
            });
            MixinTestSupport.run("download", () -> {
                downloadTests();
                return null;
            });
            MixinTestSupport.run("official", () -> {
                officialTests();
                return null;
            });
            MixinTestSupport.run("prism", () -> {
                prismTests();
                return null;
            });
            MixinTestSupport.run("server", () -> {
                serverTests();
                return null;
            });
            MixinTestSupport.run("bundled", () -> {
                bundledTests();
                return null;
            });
            MixinTestSupport.run("cli", () -> {
                cliTests();
                return null;
            });
            MixinTestSupport.run("theme", () -> {
                themeTests();
                return null;
            });
            MixinTestSupport.run("misc", () -> {
                miscTests();
                return null;
            });
        } finally {
            server.stop(0);
            try (var s = Files.walk(tmp)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
            System.clearProperty("vellum.meta");
        }
        System.exit(MixinTestSupport.finish());
    }
}
