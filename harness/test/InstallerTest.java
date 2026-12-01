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
import vellum.installer.PrismFlow;
import vellum.installer.PrismLocator;
import vellum.installer.PrismMeta;
import vellum.installer.AppImageFlow;
import vellum.installer.DesktopEntries;
import vellum.installer.PrismProcs;
import vellum.installer.PrismRunningException;
import vellum.installer.PrismPatchSet;
import vellum.installer.PrismPatcher;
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
        MixinTestSupport.eq("jvm args", List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED", "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED"),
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
        MixinTestSupport.eq("+jvmArgs", List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED", "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED"), c.get("+jvmArgs"));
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


    static byte[] binary(long seed, boolean icon, int uidCount, int nameCount, boolean decoys) {
        java.util.Random r = new java.util.Random(seed);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        java.util.function.Consumer<String> lit = t -> {
            o.write(0);
            o.writeBytes(t.getBytes(StandardCharsets.ISO_8859_1));
            o.write(0);
        };
        java.util.function.Consumer<Integer> noise = n -> {
            for (int i = 0; i < n; i++) {
                o.write(1 + r.nextInt(255));
            }
        };
        noise.accept(500);
        for (int i = 0; i < uidCount; i++) {
            lit.accept("com.mumfrey.liteloader");
            noise.accept(300);
        }
        for (int i = 0; i < nameCount; i++) {
            lit.accept("LiteLoader");
            noise.accept(200);
        }
        if (icon) {
            lit.accept("liteloader");
            noise.accept(100);
        }
        if (decoys) {
            o.writeBytes("xLiteLoaderx".getBytes(StandardCharsets.ISO_8859_1));
            o.write(0);
            lit.accept("LiteLoaders");
            lit.accept("my.com.mumfrey.liteloader.extra");
            o.writeBytes("liteloaderx".getBytes(StandardCharsets.ISO_8859_1));
            o.write(0);
        }
        noise.accept(700);
        return o.toByteArray();
    }

    static Path prog(Path dir, String rel, byte[] data, boolean exec) throws Exception {
        Path f = dir.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.write(f, data);
        try {
            Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString(exec ? "rwxr-xr-x" : "rw-r--r--"));
        } catch (UnsupportedOperationException ignored) {
        }
        return f;
    }

    static List<Integer> diffs(byte[] a, byte[] b) {
        List<Integer> d = new ArrayList<>();
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                d.add(i);
            }
        }
        return d;
    }

    static void patcherTests() throws Exception {
        byte[] orig = binary(1, true, 1, 1, true);
        Path dir = fresh("patch");
        Path f = prog(dir, "bin/prismlauncher", orig, true);
        MixinTestSupport.eq("find ignores decoys", 1, PrismPatcher.find(orig, "LiteLoader".getBytes(StandardCharsets.ISO_8859_1)).size());
        MixinTestSupport.eq("find ignores longer strings for the uid", 1, PrismPatcher.find(orig, "com.mumfrey.liteloader".getBytes(StandardCharsets.ISO_8859_1)).size());
        MixinTestSupport.eq("find icon only bounded", 1, PrismPatcher.find(orig, "liteloader".getBytes(StandardCharsets.ISO_8859_1)).size());
        PrismPatcher.Status st = PrismPatcher.status(f);
        MixinTestSupport.check("unpatched status", st.state() == PrismPatcher.State.UNPATCHED && st.summary().equals("Not patched"));
        PrismPatcher.Result r = PrismPatcher.patch(f, "9.9");
        MixinTestSupport.check("patch changed the file and wrote backup and record", r.changed() && Files.isRegularFile(PrismPatcher.backupOf(f))
                && Files.isRegularFile(PrismPatcher.recordOf(f)));
        byte[] now = Files.readAllBytes(f);
        MixinTestSupport.eq("same length", orig.length, now.length);
        MixinTestSupport.eq("backup is the original", java.util.Arrays.toString(orig), java.util.Arrays.toString(Files.readAllBytes(PrismPatcher.backupOf(f))));
        List<Integer> d = diffs(orig, now);
        MixinTestSupport.check("only the three literals changed", !d.isEmpty() && d.size() <= 22 + 10 + 10);
        int uid = PrismPatcher.find(orig, "com.mumfrey.liteloader".getBytes(StandardCharsets.ISO_8859_1)).get(0);
        byte[] want = new byte[22];
        System.arraycopy("//vellummc.github.io/m".getBytes(StandardCharsets.ISO_8859_1), 0, want, 0, 22);
        MixinTestSupport.eq("uid replaced by the 22 byte site reference", java.util.Arrays.toString(want), java.util.Arrays.toString(java.util.Arrays.copyOfRange(now, uid, uid + 22)));
        MixinTestSupport.eq("byte before and after untouched", java.util.Arrays.toString(new byte[]{orig[uid - 1], orig[uid + 22]}), java.util.Arrays.toString(new byte[]{now[uid - 1], now[uid + 22]}));
        boolean outside = true;
        List<int[]> ranges = new ArrayList<>();
        for (PrismPatchSet.Target t : PrismPatchSet.standard()) {
            for (int p : PrismPatcher.find(orig, t.old())) {
                ranges.add(new int[]{p, p + t.old().length});
            }
        }
        for (int i : d) {
            boolean in = false;
            for (int[] rg : ranges) {
                in |= i >= rg[0] && i < rg[1];
            }
            outside &= in;
        }
        MixinTestSupport.check("every changed byte lies inside a literal", outside);
        MixinTestSupport.check("decoys untouched", new String(now, StandardCharsets.ISO_8859_1).contains("xLiteLoaderx")
                && new String(now, StandardCharsets.ISO_8859_1).contains("my.com.mumfrey.liteloader.extra") && new String(now, StandardCharsets.ISO_8859_1).contains("LiteLoaders"));
        MixinTestSupport.check("patched status", PrismPatcher.status(f).state() == PrismPatcher.State.PATCHED);
        MixinTestSupport.check("executable bit kept", Files.isExecutable(f) && Files.isExecutable(PrismPatcher.backupOf(f)));
        var rec = json(PrismPatcher.recordOf(f));
        MixinTestSupport.eq("record original hash", hex("SHA-256", orig), rec.get("originalSha256"));
        MixinTestSupport.eq("record patched hash", hex("SHA-256", now), rec.get("patchedSha256"));
        MixinTestSupport.eq("record version", "9.9", rec.get("installerVersion"));
        MixinTestSupport.eq("record lists the patches", 3, arr(rec.get("patches")).size());
        long mtime = Files.getLastModifiedTime(PrismPatcher.backupOf(f)).toMillis();
        PrismPatcher.Result again = PrismPatcher.patch(f, "9.9");
        MixinTestSupport.check("second patch is a no-op", !again.changed() && again.lines().get(0).contains("Already patched")
                && java.util.Arrays.equals(now, Files.readAllBytes(f)) && Files.getLastModifiedTime(PrismPatcher.backupOf(f)).toMillis() == mtime);
        PrismPatcher.Result rest = PrismPatcher.restore(f);
        MixinTestSupport.check("restore puts the original back", rest.changed() && java.util.Arrays.equals(orig, Files.readAllBytes(f))
                && !Files.exists(PrismPatcher.backupOf(f)) && !Files.exists(PrismPatcher.recordOf(f)) && Files.isExecutable(f));
        fails("restore without a backup refused", thrown(() -> PrismPatcher.restore(f)), "no backup");
        PrismPatcher.patch(f, "9.9");
        PrismPatcher.patch(f, "9.9");
        Files.write(PrismPatcher.backupOf(f), "tampered".getBytes());
        fails("tampered backup refused on restore", thrown(() -> PrismPatcher.restore(f)), "does not match");
        MixinTestSupport.check("nothing changed after the refusal", java.util.Arrays.equals(now, Files.readAllBytes(f)));

        Path d2 = fresh("patch");
        Path g = prog(d2, "prismlauncher", orig, true);
        PrismPatcher.patch(g, "1");
        byte[] patchedG = Files.readAllBytes(g);
        patchedG[10] ^= 0x55;
        Files.write(g, patchedG);
        fails("restore refuses a file that is neither version", thrown(() -> PrismPatcher.restore(g)), "neither");

        Path d3 = fresh("patch");
        Path h = prog(d3, "prismlauncher", orig, true);
        Files.write(PrismPatcher.backupOf(h), "something".getBytes());
        fails("backup without a record refused", thrown(() -> PrismPatcher.patch(h, "1")), "without its record");
        MixinTestSupport.check("file untouched when the backup is unknown", java.util.Arrays.equals(orig, Files.readAllBytes(h)));
        Files.delete(PrismPatcher.backupOf(h));
        PrismPatcher.patch(h, "1");
        Files.write(PrismPatcher.backupOf(h), "tampered".getBytes());
        Files.write(h, orig);
        fails("a tampered backup is never overwritten", thrown(() -> PrismPatcher.patch(h, "1")), "was changed");
        MixinTestSupport.eq("tampered backup kept", "tampered", read(PrismPatcher.backupOf(h)));

        Path d4 = fresh("patch");
        Path k = prog(d4, "prismlauncher", orig, true);
        PrismPatcher.patch(k, "1");
        PrismPatcher.restore(k);
        byte[] newer = binary(2, true, 1, 1, true);
        Files.write(k, newer);
        PrismPatcher.patch(k, "2");
        MixinTestSupport.check("a new Prism version is patched with a new backup", java.util.Arrays.equals(newer, Files.readAllBytes(PrismPatcher.backupOf(k))));

        byte[] noIcon = binary(3, false, 1, 1, true);
        Path n1 = prog(fresh("patch"), "p", noIcon, true);
        PrismPatcher.Result nr = PrismPatcher.patch(n1, "1");
        MixinTestSupport.check("missing icon skipped with a note", nr.changed() && nr.lines().stream().anyMatch(l -> l.startsWith("Skipped icon key: found 0"))
                && PrismPatcher.status(n1).state() == PrismPatcher.State.PATCHED);
        Path n2 = prog(fresh("patch"), "p", binary(4, true, 1, 1, true), true);
        byte[] twoIcons = concat(Files.readAllBytes(n2), new byte[]{0}, "liteloader".getBytes(), new byte[]{0});
        Files.write(n2, twoIcons);
        PrismPatcher.Result n2r = PrismPatcher.patch(n2, "1");
        MixinTestSupport.check("two icon literals skipped", n2r.lines().stream().anyMatch(l -> l.startsWith("Skipped icon key: found 2"))
                && new String(Files.readAllBytes(n2), StandardCharsets.ISO_8859_1).contains("liteloader"));
        Path n3 = prog(fresh("patch"), "p", binary(5, true, 2, 1, false), true);
        byte[] before = Files.readAllBytes(n3);
        Throwable[] t3 = thrown(() -> PrismPatcher.patch(n3, "1"));
        fails("two uid literals refused", t3, "2 of com.mumfrey.liteloader");
        MixinTestSupport.check("refusal changes nothing", java.util.Arrays.equals(before, Files.readAllBytes(n3)) && !Files.exists(PrismPatcher.backupOf(n3))
                && !Files.exists(PrismPatcher.recordOf(n3)) && PrismPatcher.status(n3).state() == PrismPatcher.State.UNSUPPORTED);
        Path n4 = prog(fresh("patch"), "p", binary(6, true, 1, 0, false), true);
        MixinTestSupport.check("missing name is unsupported", PrismPatcher.status(n4).state() == PrismPatcher.State.UNSUPPORTED);
        byte[] rnd = new byte[4000];
        new java.util.Random(9).nextBytes(rnd);
        Path n5 = prog(fresh("patch"), "p", rnd, true);
        PrismPatcher.Status s5 = PrismPatcher.status(n5);
        MixinTestSupport.check("another program is unsupported", s5.state() == PrismPatcher.State.UNSUPPORTED && s5.summary().startsWith("Cannot patch"));
        fails("patching another program refused", thrown(() -> PrismPatcher.patch(n5, "1")), "not a supported");
        MixinTestSupport.check("missing file unsupported", PrismPatcher.status(fresh("patch").resolve("nope")).state() == PrismPatcher.State.UNSUPPORTED);

        byte[] part = binary(7, true, 1, 1, false);
        int namePos = PrismPatcher.find(part, "LiteLoader".getBytes()).get(0);
        System.arraycopy(new byte[10], 0, part, namePos, 10);
        System.arraycopy("Vellum".getBytes(), 0, part, namePos, 6);
        Path n6 = prog(fresh("patch"), "p", part, true);
        MixinTestSupport.check("partly patched status", PrismPatcher.status(n6).state() == PrismPatcher.State.PARTIAL);
        fails("partly patched refused", thrown(() -> PrismPatcher.patch(n6, "1")), "partly patched");

        Path ro = prog(fresh("patch"), "p", binary(8, true, 1, 1, false), true);
        Files.setPosixFilePermissions(ro, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
        if (!Files.isWritable(ro)) {
            fails("read-only file reported", thrown(() -> PrismPatcher.patch(ro, "1")), "read-only");
            MixinTestSupport.check("read-only file leaves nothing", !Files.exists(PrismPatcher.backupOf(ro)) && !Files.exists(PrismPatcher.recordOf(ro)));
        }
        Files.setPosixFilePermissions(ro, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        Path roDir = fresh("patchro");
        Path ro2 = prog(roDir, "p", binary(9, true, 1, 1, false), true);
        Files.setPosixFilePermissions(roDir, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
        if (!Files.isWritable(roDir)) {
            Throwable[] tt = thrown(() -> PrismPatcher.patch(ro2, "1"));
            fails("read-only folder reported with the path", tt, roDir.toString());
        }
        Files.setPosixFilePermissions(roDir, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            o.writeBytes(p);
        }
        return o.toByteArray();
    }

    static PrismLocator.Env linux(Path home, Path root, Map<String, String> vars) {
        return PrismLocator.Env.of("Linux", home, root, vars);
    }

    static void locatorTests() throws Exception {
        byte[] good = binary(11, true, 1, 1, false);
        Path base = fresh("loc");
        Path home = Files.createDirectories(base.resolve("home"));
        Path root = Files.createDirectories(base.resolve("root"));
        PrismLocator.Env env = linux(home, root, Map.of());
        MixinTestSupport.eq("nothing found in an empty system", 0, PrismLocator.detect(env).size());

        Path portable = prog(home, "Downloads/PrismLauncher-Linux-Portable-11.1.1/bin/prismlauncher", good, true);
        Files.createDirectories(portable.getParent().getParent().resolve("UserData"));
        Path squash = prog(home, "Downloads/squashfs-root/shared/bin/prismlauncher", good, true);
        Path nativeBin = prog(root, "usr/bin/prismlauncher", good, true);
        Path appimage = prog(home, "Downloads/PrismLauncher-Linux-x86_64.AppImage", "AppImage".repeat(100).getBytes(), true);
        Path flatData = Files.createDirectories(home.resolve(".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher"));
        Files.createDirectories(home.resolve(".local/share/flatpak/app/org.prismlauncher.PrismLauncher"));
        Path backup = prog(home, "Applications/PrismLauncher.backup-1/PrismLauncher-Linux-x86_64.AppImage", "AppImage".repeat(100).getBytes(), true);
        Path oldCopy = prog(home, "Applications/PrismLauncher/PrismLauncher-Linux-x86_64.AppImage.zs-old", "AppImage".repeat(100).getBytes(), true);
        Path userBin = prog(home, ".local/bin/prismlauncher", good, true);
        Path script = prog(home, "bin/prismlauncher", "#!/bin/sh\n".getBytes(), false);
        PrismLocator.Env restricted = new PrismLocator.Env("Linux", home, root, Map.of(), Files::isExecutable, p -> !p.startsWith(root.resolve("usr")));
        List<PrismLocator.Candidate> found = PrismLocator.detect(restricted);
        java.util.function.Function<Path, PrismLocator.Candidate> by = p -> found.stream().filter(c -> c.program().equals(p.toAbsolutePath().normalize())).findFirst().orElse(null);
        MixinTestSupport.check("portable tarball found", by.apply(portable) != null && by.apply(portable).kind() == PrismLocator.Kind.PORTABLE);
        MixinTestSupport.eq("portable data folder is UserData", portable.getParent().getParent().resolve("UserData").toAbsolutePath().normalize(), by.apply(portable).dataDir());
        MixinTestSupport.check("portable is patchable", by.apply(portable).canPatch() && by.apply(portable).statusLine().startsWith("Will patch"));
        MixinTestSupport.check("extracted AppImage found", by.apply(squash) != null && by.apply(squash).kind() == PrismLocator.Kind.EXTRACTED_APPIMAGE && by.apply(squash).canPatch());
        PrismLocator.Candidate nat = by.apply(nativeBin);
        MixinTestSupport.check("native package found and blocked for permission", nat != null && nat.kind() == PrismLocator.Kind.NATIVE && !nat.canPatch()
                && nat.blocked().contains(nativeBin.toAbsolutePath().normalize().toString()) && nat.blocked().contains("permission"));
        MixinTestSupport.check("user bin found", by.apply(userBin) != null && by.apply(userBin).kind() == PrismLocator.Kind.USER);
        MixinTestSupport.check("non executable script ignored", by.apply(script) == null);
        PrismLocator.Candidate ai = by.apply(appimage);
        MixinTestSupport.check("AppImage is patchable by extraction", ai != null && ai.kind() == PrismLocator.Kind.APPIMAGE && ai.canPatch() && ai.blocked() == null
                && ai.statusLine().contains("Will extract the AppImage") && ai.statusLine().contains("squashfs-root"));
        MixinTestSupport.check("backup folders are ignored", by.apply(backup) == null && by.apply(oldCopy) == null);
        PrismLocator.Candidate fp = found.stream().filter(c -> c.kind() == PrismLocator.Kind.FLATPAK).findFirst().orElse(null);
        MixinTestSupport.check("Flatpak refused as read-only", fp != null && !fp.canPatch() && fp.blocked().contains("read-only") && fp.dataDir() == null);
        MixinTestSupport.check("labels say kind and status", nat.toString().contains("Native package") && by.apply(portable).toString().contains("not patched"));

        Path dataStd = Files.createDirectories(home.resolve(".local/share/PrismLauncher"));
        Files.writeString(dataStd.resolve("prismlauncher.cfg"), "[General]\nInstanceDir=instances\n");
        MixinTestSupport.eq("standard data folder", dataStd.toAbsolutePath().normalize(), PrismLocator.dataDirFor(env, userBin));
        Path xdg = Files.createDirectories(base.resolve("xdg/PrismLauncher"));
        MixinTestSupport.eq("XDG_DATA_HOME data folder", xdg.toAbsolutePath().normalize(),
                PrismLocator.dataDirFor(linux(home, root, Map.of("XDG_DATA_HOME", base.resolve("xdg").toString())), userBin));
        Path custom = Files.createDirectories(base.resolve("custom"));
        MixinTestSupport.eq("PRISMLAUNCHER_DATA_DIR wins", custom.toAbsolutePath().normalize(),
                PrismLocator.dataDirFor(linux(home, root, Map.of("PRISMLAUNCHER_DATA_DIR", custom.toString())), userBin));
        Path pt = prog(base, "ptx/bin/prismlauncher", good, true);
        Files.writeString(base.resolve("ptx/portable.txt"), "");
        MixinTestSupport.eq("portable.txt makes the root the data folder", base.resolve("ptx").toAbsolutePath().normalize(), PrismLocator.dataDirFor(env, pt));
        MixinTestSupport.eq("default data folder", dataStd, PrismLocator.defaultDataDir(env));

        PrismLocator.Candidate c1 = PrismLocator.choose(env, portable);
        MixinTestSupport.check("choose a file", c1.program().equals(portable.toAbsolutePath().normalize()));
        PrismLocator.Candidate c2 = PrismLocator.choose(env, home.resolve("Downloads/PrismLauncher-Linux-Portable-11.1.1"));
        MixinTestSupport.check("choose a folder searches below it", c2.program().equals(portable.toAbsolutePath().normalize()));
        PrismLocator.Candidate c3 = PrismLocator.choose(env, home.resolve("Downloads/squashfs-root"));
        MixinTestSupport.check("choose squashfs-root", c3.program().equals(squash.toAbsolutePath().normalize()) && c3.kind() == PrismLocator.Kind.EXTRACTED_APPIMAGE);
        MixinTestSupport.check("choose an AppImage file", PrismLocator.choose(env, appimage).kind() == PrismLocator.Kind.APPIMAGE && PrismLocator.choose(env, appimage).blocked() == null);
        fails("choose a missing path", thrown(() -> PrismLocator.choose(env, home.resolve("nothing"))), "does not exist");
        Path emptyDir = Files.createDirectories(home.resolve("emptydir/a/b"));
        fails("choose a folder without Prism", thrown(() -> PrismLocator.choose(env, home.resolve("emptydir"))), "No Prism program");
        PrismLocator.Candidate c4 = PrismLocator.choose(env, flatData.getParent().getParent());
        MixinTestSupport.check("choose a Flatpak folder is refused", c4.kind() == PrismLocator.Kind.FLATPAK);
        Path unk = prog(base, "chosen/prismlauncher", good, true);
        MixinTestSupport.check("chosen program outside known places", PrismLocator.choose(env, unk).kind() == PrismLocator.Kind.CUSTOM);

        Path wbase = fresh("loc");
        Path wh = Files.createDirectories(wbase.resolve("home"));
        Path local = wbase.resolve("local");
        Path exe = prog(local, "Programs/PrismLauncher/prismlauncher.exe", good, false);
        PrismLocator.Env win = PrismLocator.Env.of("Windows 11", wh, wbase.resolve("c"), Map.of("LOCALAPPDATA", local.toString(), "APPDATA", wbase.resolve("roaming").toString()));
        List<PrismLocator.Candidate> wf = PrismLocator.detect(win);
        MixinTestSupport.check("Windows install found", wf.size() == 1 && wf.get(0).kind() == PrismLocator.Kind.WINDOWS && wf.get(0).canPatch());
        Files.createDirectories(wbase.resolve("roaming/PrismLauncher"));
        MixinTestSupport.eq("Windows data folder", wbase.resolve("roaming/PrismLauncher").toAbsolutePath().normalize(), PrismLocator.detect(win).get(0).dataDir());
        Path pf = prog(wbase, "pf/PrismLauncher/prismlauncher.exe", good, false);
        MixinTestSupport.eq("ProgramFiles install found too", 2, PrismLocator.detect(PrismLocator.Env.of("Windows 10", wh, wbase.resolve("c"),
                Map.of("LOCALAPPDATA", local.toString(), "ProgramFiles", wbase.resolve("pf").toString()))).size());

        Path mbase = fresh("loc");
        Path mh = Files.createDirectories(mbase.resolve("home"));
        Path mroot = Files.createDirectories(mbase.resolve("root"));
        Path app = prog(mroot, "Applications/Prism Launcher.app/Contents/MacOS/prismlauncher", good, true);
        Path app2 = prog(mh, "Applications/PrismLauncher.app/Contents/MacOS/prismlauncher", good, true);
        Files.createDirectories(mh.resolve("Library/Application Support/PrismLauncher"));
        PrismLocator.Env mac = PrismLocator.Env.of("Mac OS X", mh, mroot, Map.of());
        List<PrismLocator.Candidate> mf = PrismLocator.detect(mac);
        MixinTestSupport.check("macOS apps found", mf.size() == 2 && mf.stream().allMatch(c -> c.kind() == PrismLocator.Kind.MAC_APP));
        MixinTestSupport.eq("macOS data folder", mh.resolve("Library/Application Support/PrismLauncher").toAbsolutePath().normalize(), mf.get(0).dataDir());
    }

    static Pick seedPick(String v, String mcs) throws Exception {
        return pick(v, mcs, v.contains("-"));
    }

    static Artifact siteArt(String v) throws Exception {
        return new Artifact("vellum-client-" + v + ".jar", "https://github.com/VellumMC/Vellum/releases/download/" + v + "/vellum-client-" + v + ".jar",
                hex("SHA-1", clientJar(v)), hex("SHA-256", clientJar(v)), clientJar(v).length);
    }

    static void prismMetaTests() throws Exception {
        Path data = fresh("pdata");
        Pick p = seedPick("1.1.0", "26.3,26.2");
        Files.writeString(data.resolve("metacache"), "{\"version\":\"1\",\"entries\":[{\"base\":\"meta\",\"path\":\"net.minecraft/index.json\",\"md5sum\":\"abc\",\"etag\":\"\",\"last_changed_timestamp\":5,\"eternal\":true}]}");
        Report r = PrismMeta.seedClient(data, p, LOCAL, AGENT, Progress.NONE);
        MixinTestSupport.check("no meta files are written into Prism's data folder", !Files.exists(data.resolve("meta")));
        Path jar = data.resolve("libraries/net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar");
        MixinTestSupport.check("client jar placed where Prism resolves the library", Files.isRegularFile(jar)
                && hex("SHA-1", Files.readAllBytes(jar)).equals(p.client().artifact().sha1()));
        Map<String, Object> cache = json(data.resolve("metacache"));
        MixinTestSupport.eq("metacache version", "1", cache.get("version"));
        List<Object> ents = arr(cache.get("entries"));
        MixinTestSupport.eq("other cache entries preserved and ours added", 2, ents.size());
        Map<String, Object> mine = obj(ents.get(1));
        MixinTestSupport.eq("cache entry base", "libraries", mine.get("base"));
        MixinTestSupport.eq("cache entry path", "net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar", mine.get("path"));
        MixinTestSupport.eq("cache entry md5", hex("MD5", Files.readAllBytes(jar)), mine.get("md5sum"));
        MixinTestSupport.eq("cache entry timestamp is the file time", Files.getLastModifiedTime(jar).toMillis(), mine.get("last_changed_timestamp"));
        MixinTestSupport.eq("cache entry eternal", Boolean.TRUE, mine.get("eternal"));
        MixinTestSupport.check("cache entry for meta untouched", "abc".equals(obj(ents.get(0)).get("md5sum")));
        MixinTestSupport.check("cache was backed up", Files.list(data).anyMatch(x -> x.getFileName().toString().startsWith("metacache.vellum-backup-")));
        MixinTestSupport.check("report names the files", r.text().contains(jar.toString()) && r.text().contains("metacache"));
        Report r2 = PrismMeta.seedClient(data, p, LOCAL, AGENT, Progress.NONE);
        MixinTestSupport.check("re-seeding skips the jar", r2.text().contains("client jar already present"));
        Path bad = fresh("pdata");
        Files.writeString(bad.resolve("metacache"), "not json");
        Report rb = PrismMeta.seedClient(bad, seedPick("1.0.0", "26.2"), LOCAL, AGENT, Progress.NONE);
        MixinTestSupport.check("invalid metacache left alone with a warning", read(bad.resolve("metacache")).equals("not json") && rb.warnings().size() == 1);
        Path none = fresh("pdata").resolve("missing");
        fails("missing data folder reported", thrown(() -> PrismMeta.seedClient(none, p, LOCAL, AGENT, Progress.NONE)), "Start Prism once");
        Pick broken = new Pick("1.0.0", "release", List.of("26.2"), JarSource.remote(new Artifact("vellum-client-1.0.0.jar", base + "/f/vellum-client-1.0.0.jar",
                "0".repeat(40), "0".repeat(64), p.client().artifact().size())), p.server(), false);
        Path bd = fresh("pdata");
        fails("a bad jar aborts seeding", thrown(() -> PrismMeta.seedClient(bd, broken, LOCAL, AGENT, Progress.NONE)), "SHA-256");

        String uid = "//vellummc.github.io/m";
        MixinTestSupport.eq("site uid has the length of the replaced literal", 22, uid.length());
        Path out = fresh("site");
        Artifact art = siteArt("1.1.0");
        Report sr = PrismMeta.siteMetadata(out, "1.1.0", List.of("26.3", "26.2"), art, "2026-03-01T12:00:00+00:00");
        Path idx = out.resolve("m/index.json");
        MixinTestSupport.check("index and components written under m/", Files.isRegularFile(idx) && Files.isRegularFile(out.resolve("m/1.1.0+26.3.json"))
                && Files.isRegularFile(out.resolve("m/1.1.0+26.2.json")));
        Map<String, Object> index = json(idx);
        MixinTestSupport.eq("index keys", "[formatVersion, uid, name, versions]", index.keySet().toString());
        MixinTestSupport.eq("index uid is the site uid", uid, index.get("uid"));
        MixinTestSupport.eq("index name", "Vellum", index.get("name"));
        List<Object> vs = arr(index.get("versions"));
        MixinTestSupport.eq("two entries for two Minecraft versions", 2, vs.size());
        MixinTestSupport.eq("entry keys", "[version, type, releaseTime, requires, recommended, sha256]", obj(vs.get(0)).keySet().toString());
        for (Object o : vs) {
            Map<String, Object> e = obj(o);
            Path comp = out.resolve("m/" + e.get("version") + ".json");
            MixinTestSupport.eq("index sha256 matches the component file " + e.get("version"), hex("SHA-256", Files.readAllBytes(comp)), e.get("sha256"));
            Map<String, Object> c = json(comp);
            MixinTestSupport.eq("component keys " + e.get("version"), "[formatVersion, uid, name, version, type, releaseTime, order, mcVersion, requires, mainClass, +jvmArgs, libraries]", c.keySet().toString());
            MixinTestSupport.eq("component uid is the site uid", uid, c.get("uid"));
            MixinTestSupport.eq("component version is the id", e.get("version"), c.get("version"));
            MixinTestSupport.eq("component requires minecraft", obj(arr(c.get("requires")).get(0)).get("equals"), c.get("mcVersion"));
            Map<String, Object> lib = obj(arr(c.get("libraries")).get(0));
            Map<String, Object> artifact = obj(obj(lib.get("downloads")).get("artifact"));
            MixinTestSupport.eq("library name", "net.vellum:vellum-client:1.1.0", lib.get("name"));
            MixinTestSupport.eq("library path", "net/vellum/vellum-client/1.1.0/vellum-client-1.1.0.jar", artifact.get("path"));
            MixinTestSupport.eq("library url is the release url", art.url(), artifact.get("url"));
            MixinTestSupport.eq("library sha1", hex("SHA-1", clientJar("1.1.0")), artifact.get("sha1"));
            MixinTestSupport.eq("main class", "vellum.launch.ClientMain", c.get("mainClass"));
            MixinTestSupport.eq("jvm args", List.of("-XX:SoftRefLRUPolicyMSPerMB=0", "--enable-native-access=ALL-UNNAMED", "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED"), c.get("+jvmArgs"));
        }
        MixinTestSupport.eq("recommended per minecraft version", 2L, vs.stream().filter(o -> Boolean.TRUE.equals(obj(o).get("recommended"))).count());
        MixinTestSupport.check("report names the files", sr.text().contains(idx.toString()));
        String first = read(idx);
        PrismMeta.siteMetadata(out, "1.1.0", List.of("26.3", "26.2"), art, "2026-03-01T12:00:00+00:00");
        MixinTestSupport.eq("same inputs give the same index", first, read(idx));
        PrismMeta.siteMetadata(out, "1.0.0", List.of("26.2"), siteArt("1.0.0"), "2026-02-01T00:00:00+00:00");
        List<Object> vs2 = arr(json(idx).get("versions"));
        MixinTestSupport.eq("older version merged and the newer ones kept", List.of("1.1.0+26.3", "1.1.0+26.2", "1.0.0"), vs2.stream().map(o -> obj(o).get("version")).toList());
        MixinTestSupport.eq("one recommended per minecraft version", List.of(true, true, false), vs2.stream().map(o -> obj(o).get("recommended")).toList());
        PrismMeta.siteMetadata(out, "1.2.0-rc1", List.of("26.3"), siteArt("1.2.0-rc1"), "2026-04-01T00:00:00+00:00");
        List<Object> vs3 = arr(json(idx).get("versions"));
        MixinTestSupport.eq("newest first with the prerelease on top", "1.2.0-rc1", obj(vs3.get(0)).get("version"));
        MixinTestSupport.eq("a prerelease is a snapshot and never recommended", "snapshot|false", obj(vs3.get(0)).get("type") + "|" + obj(vs3.get(0)).get("recommended"));
        fails("bad version refused", thrown(() -> PrismMeta.siteMetadata(fresh("site"), "../x", List.of("26.3"), art, "2026-03-01T12:00:00+00:00")), "bad version");
        fails("no minecraft version refused", thrown(() -> PrismMeta.siteMetadata(fresh("site"), "1.0", List.of(), art, "2026-03-01T12:00:00+00:00")), "Minecraft");
        fails("bad time refused", thrown(() -> PrismMeta.siteMetadata(fresh("site"), "1.0", List.of("26.3"), art, "yesterday")), "release time");
        fails("http url refused", thrown(() -> PrismMeta.siteMetadata(fresh("site"), "1.0", List.of("26.3"), new Artifact("a.jar", "http://x/a.jar", art.sha1(), art.sha256(), art.size()), "2026-03-01T12:00:00+00:00")), "https");
        Path foreign = fresh("site");
        Files.createDirectories(foreign.resolve("m"));
        Files.writeString(foreign.resolve("m/index.json"), "{\"formatVersion\":1,\"uid\":\"other\",\"versions\":[]}");
        fails("a foreign index is refused", thrown(() -> PrismMeta.siteMetadata(foreign, "1.0", List.of("26.3"), art, "2026-03-01T12:00:00+00:00")), "not an index");
        Path jarFile = fresh("jars").resolve("vellum-client-2.0.0.jar");
        Files.write(jarFile, clientJar("2.0.0"));
        Artifact described = PrismMeta.describeJar(jarFile, "https://github.com/x/y/releases/download/2.0.0/vellum-client-2.0.0.jar");
        MixinTestSupport.check("jar described", described.size() == clientJar("2.0.0").length && described.sha1().equals(hex("SHA-1", clientJar("2.0.0"))) && described.name().equals("vellum-client-2.0.0.jar"));

        Path cliOut = fresh("sitecli");
        StringBuilder o = new StringBuilder();
        StringBuilder e = new StringBuilder();
        String url = "https://github.com/VellumMC/Vellum/releases/download/2.0.0/vellum-client-2.0.0.jar";
        MixinTestSupport.eq("site meta cli", 0, cli2(o, e, linux(cliOut, cliOut, Map.of()), null, "--cli", "prism-site-meta", "--out", cliOut.toString(), "--version", "2.0.0", "--mc", "26.3", "--mc", "26.2",
                "--jar", jarFile.toString(), "--url", url, "--release-time", "2026-05-01T00:00:00+00:00"));
        MixinTestSupport.check("cli wrote both Minecraft versions with the release url", Files.isRegularFile(cliOut.resolve("m/2.0.0+26.3.json")) && Files.isRegularFile(cliOut.resolve("m/2.0.0+26.2.json"))
                && read(cliOut.resolve("m/2.0.0+26.3.json")).contains(url) && o.toString().contains("Done."));
        MixinTestSupport.eq("site meta cli merges the next release", 0, cli2(o, e, linux(cliOut, cliOut, Map.of()), null, "--cli", "prism-site-meta", "--out", cliOut.toString(), "--version", "2.1.0", "--mc", "26.3",
                "--jar", jarFile.toString(), "--url", url, "--release-time", "2026-06-01T00:00:00+00:00"));
        MixinTestSupport.eq("merged index keeps older versions", List.of("2.1.0", "2.0.0+26.3", "2.0.0+26.2"), arr(json(cliOut.resolve("m/index.json")).get("versions")).stream().map(x -> obj(x).get("version")).toList());
        MixinTestSupport.eq("site meta cli without jar", 2, cli2(o, e, linux(cliOut, cliOut, Map.of()), null, "--cli", "prism-site-meta", "--out", cliOut.toString(), "--version", "1", "--mc", "26.3", "--url", url));
        MixinTestSupport.eq("site meta cli without mc", 2, cli2(o, e, linux(cliOut, cliOut, Map.of()), null, "--cli", "prism-site-meta", "--out", cliOut.toString(), "--version", "1", "--jar", jarFile.toString(), "--url", url));
        e.setLength(0);
        MixinTestSupport.eq("site meta cli with a bad time", 1, cli2(o, e, linux(cliOut, cliOut, Map.of()), null, "--cli", "prism-site-meta", "--out", cliOut.toString(), "--version", "3.0.0", "--mc", "26.3",
                "--jar", jarFile.toString(), "--url", url, "--release-time", "soon"));
        MixinTestSupport.check("and says why", e.toString().contains("release time"));
    }

    static void flowTests() throws Exception {
        Path base = fresh("flow");
        Path home = Files.createDirectories(base.resolve("home"));
        Path root = Files.createDirectories(base.resolve("root"));
        byte[] bin = binary(21, true, 1, 1, true);
        Path prog = prog(home, "PrismLauncher/bin/prismlauncher", bin, true);
        Path data = Files.createDirectories(home.resolve(".local/share/PrismLauncher"));
        PrismLocator.Env env = linux(home, root, Map.of());
        Pick p = bundled("0.0.1-test", "26.3").pick(null);
        PrismLocator.Candidate c = PrismLocator.detect(env).get(0);
        Report r = PrismFlow.patch(NOTHING, AGENT, c, p, Progress.NONE);
        MixinTestSupport.check("flow patched the program", PrismPatcher.status(prog).state() == PrismPatcher.State.PATCHED);
        MixinTestSupport.check("flow placed the jar with no network and wrote no meta files", !Files.exists(data.resolve("meta"))
                && Files.isRegularFile(data.resolve("libraries/net/vellum/vellum-client/0.0.1-test/vellum-client-0.0.1-test.jar")));
        MixinTestSupport.check("report names files, steps and the restart note", r.text().contains(prog.toAbsolutePath().normalize().toString())
                && r.text().contains(PrismPatcher.backupOf(prog.toAbsolutePath().normalize()).toString()) && r.text().contains("Install Loader, Vellum")
                && r.text().contains("Restart it") && r.text().contains("Close Prism before"));
        MixinTestSupport.check("backup exists", Files.isRegularFile(PrismPatcher.backupOf(prog)));
        Report rr = PrismFlow.restore(PrismLocator.choose(env, prog));
        MixinTestSupport.check("flow restored the program", java.util.Arrays.equals(bin, Files.readAllBytes(prog)) && rr.text().contains("Restored"));
        Path nodata = fresh("flow");
        Path prog2 = prog(nodata, "home/PrismLauncher/bin/prismlauncher", bin, true);
        PrismLocator.Env env2 = linux(nodata.resolve("home"), nodata.resolve("root"), Map.of());
        Report r2 = PrismFlow.patch(NOTHING, AGENT, PrismLocator.detect(env2).get(0), p, Progress.NONE);
        MixinTestSupport.check("without a data folder the program is patched and the user is told", r2.warnings().size() == 1 && r2.warnings().get(0).contains("Start Prism once")
                && PrismPatcher.status(prog2).state() == PrismPatcher.State.PATCHED);
        PrismLocator.Candidate blocked = new PrismLocator.Candidate(PrismLocator.Kind.FLATPAK, "x", prog2, null, "read-only reason", PrismPatcher.status(prog2));
        fails("blocked candidates are refused", thrown(() -> PrismFlow.patch(NOTHING, AGENT, blocked, p, Progress.NONE)), "read-only reason");

        Path cbase = fresh("cliprism");
        Path chome = Files.createDirectories(cbase.resolve("home"));
        Path croot = Files.createDirectories(cbase.resolve("root"));
        PrismLocator.Env cenv = linux(chome, croot, Map.of());
        Bundled bd = bundled("0.0.1-test", "26.3");
        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        MixinTestSupport.eq("status with nothing installed", 0, cli2(out, err, cenv, bd, "--cli", "prism-status"));
        MixinTestSupport.check("status says none found", out.toString().contains("No Prism Launcher was found"));
        err.setLength(0);
        MixinTestSupport.eq("patch with nothing installed fails", 1, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-patch", "--prism", "auto", "--offline"));
        MixinTestSupport.check("patch failure explains", err.toString().contains("No Prism program that can be patched"));
        Path cprog = prog(chome, "PrismLauncher/bin/prismlauncher", bin, true);
        Path cdata = Files.createDirectories(chome.resolve(".local/share/PrismLauncher"));
        out.setLength(0);
        MixinTestSupport.eq("status lists the program", 0, cli2(out, err, cenv, bd, "--cli", "prism-status"));
        MixinTestSupport.check("status line has the path and the plan", out.toString().contains(cprog.toAbsolutePath().normalize().toString()) && out.toString().contains("Will patch")
                && out.toString().contains("seen: found on disk"));
        out.setLength(0);
        MixinTestSupport.eq("patch auto", 0, cli2(out, err, cenv, bd, "--cli", "prism-patch", "--prism", "auto", "--offline"));
        MixinTestSupport.check("patch output names the backup", out.toString().contains(".vellum-orig") && out.toString().contains("Done."));
        MixinTestSupport.check("patched", PrismPatcher.status(cprog).state() == PrismPatcher.State.PATCHED && Files.isRegularFile(cdata.resolve("libraries/net/vellum/vellum-client/0.0.1-test/vellum-client-0.0.1-test.jar")));
        out.setLength(0);
        MixinTestSupport.eq("patch again is fine", 0, cli2(out, err, cenv, bd, "--cli", "prism-patch", "--prism", cprog.toString(), "--offline"));
        MixinTestSupport.check("second patch says so", out.toString().contains("Already patched"));
        out.setLength(0);
        cli2(out, err, cenv, bd, "--cli", "prism-status", "--prism", cprog.toString());
        MixinTestSupport.check("status shows patched", out.toString().contains("Patched"));
        MixinTestSupport.eq("restore without --prism", 2, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-restore"));
        MixinTestSupport.eq("patch without --prism", 2, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-patch", "--offline"));
        out.setLength(0);
        MixinTestSupport.eq("restore", 0, cli2(out, err, cenv, bd, "--cli", "prism-restore", "--prism", cprog.toString()));
        MixinTestSupport.check("restored", java.util.Arrays.equals(bin, Files.readAllBytes(cprog)));
        err.setLength(0);
        MixinTestSupport.eq("restore twice fails", 1, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-restore", "--prism", cprog.toString()));
        prog(chome, "Downloads/squashfs-root/shared/bin/prismlauncher", bin, true);
        err.setLength(0);
        MixinTestSupport.eq("two programs need a choice", 1, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-patch", "--prism", "auto", "--offline"));
        MixinTestSupport.check("choice message lists both", err.toString().contains("Several Prism programs") && err.toString().contains("squashfs-root"));
        err.setLength(0);
        MixinTestSupport.eq("explicit path to a missing file fails", 1, cli2(new StringBuilder(), err, cenv, bd, "--cli", "prism-patch", "--prism", chome.resolve("nope").toString(), "--offline"));
    }

    static int cli2(StringBuilder out, StringBuilder err, PrismLocator.Env env, Bundled bundled, String... args) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        int code = Cli.run(args, new PrintStream(o, true, StandardCharsets.UTF_8), new PrintStream(e, true, StandardCharsets.UTF_8), NOTHING, bundled, env);
        out.append(o.toString(StandardCharsets.UTF_8));
        err.append(e.toString(StandardCharsets.UTF_8));
        return code;
    }


    static byte[] appImageBytes(long seed) {
        byte[] b = new byte[3000];
        new java.util.Random(seed).nextBytes(b);
        b[0] = 0x7f;
        b[1] = 'E';
        b[2] = 'L';
        b[3] = 'F';
        b[8] = 'A';
        b[9] = 'I';
        b[10] = 2;
        return b;
    }

    static final java.util.concurrent.atomic.AtomicInteger RUNS = new java.util.concurrent.atomic.AtomicInteger();
    static final List<List<String>> RUN_CMDS = new ArrayList<>();
    static final List<Path> RUN_DIRS = new ArrayList<>();

    static PrismProcs.Runner fakeExtract(int exit, boolean timeout) {
        return (cmd, dir, t) -> {
            RUNS.incrementAndGet();
            RUN_CMDS.add(cmd);
            RUN_DIRS.add(dir);
            if (timeout) {
                return new PrismProcs.Result(-1, "", true);
            }
            if (exit != 0) {
                return new PrismProcs.Result(exit, "squashfs: bad magic\nfailed", false);
            }
            Path root = dir.resolve("squashfs-root");
            Files.createDirectories(root.resolve("shared/bin"));
            Files.write(root.resolve("shared/bin/prismlauncher"), binary(100 + RUNS.get(), true, 1, 1, true));
            root.resolve("shared/bin/prismlauncher").toFile().setExecutable(true);
            Files.writeString(root.resolve("AppRun"), "#!/bin/sh\n");
            root.resolve("AppRun").toFile().setExecutable(true);
            return new PrismProcs.Result(0, "", false);
        };
    }

    record Fx(Path home, Path root, Path appDir, Path image, Path data, PrismLocator.Env env) {
    }

    static Fx appFixture(String name, PrismProcs.Runner runner, PrismProcs.Reader procs) throws Exception {
        Path base = fresh(name);
        Path home = Files.createDirectories(base.resolve("home"));
        Path root = Files.createDirectories(base.resolve("root"));
        Path appDir = Files.createDirectories(home.resolve("Applications/Prism Launcher"));
        Path image = appDir.resolve("PrismLauncher-Linux-x86_64.AppImage");
        Files.write(image, appImageBytes(1));
        image.toFile().setExecutable(true);
        Path data = Files.createDirectories(appDir.resolve("data"));
        Path apps = Files.createDirectories(home.resolve(".local/share/applications"));
        Files.writeString(apps.resolve("org.prismlauncher.PrismLauncher.desktop"), "[Desktop Entry]\nName=Prism Launcher\nExec=\"" + image + "\" -d \"" + data
                + "\" %U\nIcon=prism-icon\nCategories=Game;Custom;\n");
        PrismLocator.Env env = PrismLocator.Env.of("Linux", home, root, Map.of()).withRunner(runner).withProcs(procs);
        return new Fx(home, root, appDir, image, data, env);
    }

    static PrismProcs.Proc proc(long pid, long ppid, Path exe, Path cwd, String... args) {
        return new PrismProcs.Proc(pid, ppid, List.of(args), exe, cwd);
    }

    static void procTests() throws Exception {
        MixinTestSupport.eq("dash d", "/a", PrismProcs.dataArg(List.of("x", "-d", "/a")));
        MixinTestSupport.eq("long dir", "/b", PrismProcs.dataArg(List.of("x", "--dir", "/b")));
        MixinTestSupport.eq("dir equals", "/c", PrismProcs.dataArg(List.of("x", "--dir=/c")));
        MixinTestSupport.eq("dash d equals", "/e", PrismProcs.dataArg(List.of("x", "-d=/e")));
        MixinTestSupport.check("no data argument", PrismProcs.dataArg(List.of("x", "--launch", "a")) == null && PrismProcs.dataArg(List.of("x", "-d")) == null);
        Path cwd = Path.of("/work");
        Path img = Path.of("/home/u/Apps/PrismLauncher-Linux-x86_64.AppImage");
        List<PrismProcs.Proc> list = List.of(
                proc(10, 1, img, cwd, img.toString(), "-d", "/home/u/Apps/data"),
                proc(11, 10, null, cwd, "/tmp/.mount_PrismLabcdef/bin/prismlauncher", "-d", "/home/u/Apps/data"),
                proc(20, 1, null, cwd, "/opt/Prism/bin/prismlauncher", "--dir=/srv/pdata"),
                proc(30, 1, null, Path.of("/rel"), "prismlauncher", "-d", "data"),
                proc(40, 1, null, cwd, "/usr/bin/bash", "-c", "echo prismlauncher"),
                proc(50, 49, null, cwd, "/tmp/.mount_PrismLzzzzzz/bin/prismlauncher"),
                proc(60, 1, null, cwd, "/usr/bin/java", "-jar", "vellum-installer.jar"));
        List<PrismProcs.Running> run = PrismProcs.findPrism(list, 999);
        MixinTestSupport.eq("AppImage runtime and mounted child merge into one", 4, run.size());
        MixinTestSupport.check("AppImage program is the file, not the mount", run.get(0).program().equals(img) && !run.get(0).mountOnly());
        MixinTestSupport.eq("AppImage data dir from the argument", Path.of("/home/u/Apps/data"), run.get(0).dataDir());
        MixinTestSupport.eq("native binary with dir equals", Path.of("/srv/pdata"), run.get(1).dataDir());
        MixinTestSupport.eq("relative program and data resolved against the working folder", Path.of("/rel/data"), run.get(2).dataDir());
        MixinTestSupport.check("a mount without a parent is flagged", run.get(3).mountOnly() && run.get(3).dataDir() == null);
        MixinTestSupport.check("own pid skipped", PrismProcs.findPrism(list, 10).stream().noneMatch(r -> r.pid() == 10));
        MixinTestSupport.check("unrelated processes ignored", run.stream().noneMatch(r -> r.pid() == 40 || r.pid() == 60));

        List<PrismProcs.Proc> ps = PrismProcs.parsePs("  123     1 /usr/bin/prismlauncher -d /data\n   99     1 bash\nbad line\n  124   123 \"/tmp/x y/PrismLauncher.AppImage\" --dir=/d\n");
        MixinTestSupport.check("ps parsed", ps.size() == 3 && ps.get(0).pid() == 123 && ps.get(1).args().equals(List.of("bash")) && ps.get(2).args().get(0).equals("/tmp/x y/PrismLauncher.AppImage")
                && ps.get(2).ppid() == 123);
        String pwsh = "\"ProcessId\",\"ParentProcessId\",\"CommandLine\"\n\"5\",\"1\",\"\"\"C:\\Program Files\\Prism\\prismlauncher.exe\"\" -d D:\\data\"\n\"6\",\"1\",\"\"\n";
        List<PrismProcs.Proc> pw = PrismProcs.parsePowerShell(pwsh);
        MixinTestSupport.check("PowerShell csv parsed", pw.size() == 1 && pw.get(0).args().get(0).equals("C:\\Program Files\\Prism\\prismlauncher.exe")
                && PrismProcs.dataArg(pw.get(0).args()).equals("D:\\data"));
        String wmic = "\nNode,CommandLine,ParentProcessId,ProcessId\nPC,\"C:\\Prism\\prismlauncher.exe\" --dir=E:\\p,4,77\nPC,,0,0\n";
        List<PrismProcs.Proc> wm = PrismProcs.parseWmic(wmic.replace("PC,\"C:\\Prism", "PC,\"\"\"C:\\Prism").replace("exe\" --dir", "exe\"\" --dir").replace("E:\\p,4,77", "E:\\p\",4,77"));
        MixinTestSupport.check("wmic csv parsed", wm.size() == 1 && wm.get(0).pid() == 77 && wm.get(0).ppid() == 4 && PrismProcs.dataArg(wm.get(0).args()).equals("E:\\p"));

        Path proc = fresh("procfs");
        Path d1 = Files.createDirectories(proc.resolve("123"));
        Files.write(d1.resolve("cmdline"), ("/x/Prism.AppImage\0-d\0/data dir\0").getBytes(StandardCharsets.UTF_8));
        Files.writeString(d1.resolve("stat"), "123 (Prism Launcher) S 77 1 1 0 -1");
        Files.createSymbolicLink(d1.resolve("exe"), Path.of("/x/Prism.AppImage"));
        Files.createDirectories(proc.resolve("self"));
        Files.createDirectories(proc.resolve("456"));
        List<PrismProcs.Proc> fs = PrismProcs.procFs(proc).read();
        MixinTestSupport.check("procfs reader", fs.size() == 1 && fs.get(0).pid() == 123 && fs.get(0).ppid() == 77 && fs.get(0).args().equals(List.of("/x/Prism.AppImage", "-d", "/data dir"))
                && fs.get(0).exe().equals(Path.of("/x/Prism.AppImage")));
    }

    static void desktopTests() throws Exception {
        Path home = Path.of("/home/u");
        String text = "[Desktop Entry]\nName=Prism Launcher\nExec=env FOO=1 \"/home/u/My Apps/Prism.AppImage\" -d \"~/My Apps/data\" %U\nIcon=prism\nCategories=Game;\n"
                + "[Desktop Action x]\nExec=ignored\nName=Other\n";
        DesktopEntries.Entry e = DesktopEntries.parse(Path.of("org.prismlauncher.PrismLauncher.desktop"), text);
        MixinTestSupport.eq("entry name", "Prism Launcher", e.name());
        MixinTestSupport.eq("entry program with env and quotes", "/home/u/My Apps/Prism.AppImage", e.program(home));
        MixinTestSupport.eq("entry data dir with tilde", "/home/u/My Apps/data", e.dataDir(home));
        MixinTestSupport.eq("icon and categories", "prism|Game;", e.icon() + "|" + e.categories());
        MixinTestSupport.check("field codes dropped", !e.args(home).contains("%U"));
        DesktopEntries.Entry fp = DesktopEntries.parse(Path.of("x.desktop"), "[Desktop Entry]\nName=Prism\nExec=/usr/bin/flatpak run --branch=stable org.prismlauncher.PrismLauncher %U\n");
        MixinTestSupport.check("flatpak entry detected", fp.flatpak(home) && !e.flatpak(home));
        for (String path : new String[]{"/plain/p.sh", "/with space/p.sh", "/dollar$/and`tick/q\"uote/back\\slash.sh"}) {
            MixinTestSupport.eq("exec quoting round trip " + path, path, DesktopEntries.execArgs(DesktopEntries.quoteExec(path) + " %U", home).get(0));
        }
        Path dir = fresh("deskdir");
        Files.writeString(dir.resolve("a.desktop"), text);
        Files.writeString(dir.resolve("firefox.desktop"), "[Desktop Entry]\nName=Firefox\nExec=firefox\n");
        Files.writeString(dir.resolve("PrismFile.desktop"), "[Desktop Entry]\nName=Game\nExec=/x/y\n");
        MixinTestSupport.eq("only Prism entries are read", 2, DesktopEntries.read(List.of(dir, dir.resolve("missing"))).size());
    }

    static void detectionTests() throws Exception {
        Fx fx = appFixture("det", PrismProcs.noRunner(), PrismProcs.none());
        List<PrismLocator.Candidate> list = PrismLocator.detect(fx.env());
        MixinTestSupport.eq("one merged entry", 1, list.size());
        PrismLocator.Candidate c = list.get(0);
        MixinTestSupport.check("AppImage kind and program", c.kind() == PrismLocator.Kind.APPIMAGE && c.program().equals(fx.image().toAbsolutePath().normalize()));
        MixinTestSupport.check("sources listed", c.sources().contains("found on disk") && c.sources().contains("desktop entry org.prismlauncher.PrismLauncher.desktop"));
        MixinTestSupport.check("data dir from the desktop entry", c.dataDir().equals(fx.data().toAbsolutePath().normalize()) && c.dataSource().equals("desktop entry"));
        MixinTestSupport.eq("icon and categories remembered", "prism-icon|Game;Custom;", c.icon() + "|" + c.categories());
        MixinTestSupport.check("label shows kind and data with a short home", c.toString().equals("AppImage, not patched, data: ~/Applications/Prism Launcher/data"));
        Path procData = Files.createDirectories(fx.appDir().resolve("procdata"));
        PrismProcs.Reader procs = () -> List.of(proc(10, 1, fx.image(), fx.home(), fx.image().toString(), "-d", procData.toString()),
                proc(11, 10, null, fx.home(), "/tmp/.mount_PrismLabc/bin/prismlauncher", "-d", procData.toString()));
        PrismLocator.Candidate run = PrismLocator.detect(fx.env().withProcs(procs)).get(0);
        MixinTestSupport.check("running process wins the data dir", run.running() && run.pid() == 10 && run.dataDir().equals(procData.toAbsolutePath().normalize())
                && run.dataSource().equals("process argument") && run.sources().contains("running"));
        MixinTestSupport.check("running shown in the label and refused by canPatch", run.toString().startsWith("AppImage, running") && !run.canPatch()
                && run.statusLine().equals("Prism is running. Close it, then press Patch Prism."));
        List<PrismLocator.Candidate> now = PrismLocator.refreshRunning(fx.env().withProcs(procs), list);
        MixinTestSupport.check("refresh flips the running flag", now.get(0).running() && now.get(0).toString().contains("running") && !list.get(0).running());
        List<PrismLocator.Candidate> back = PrismLocator.refreshRunning(fx.env(), now);
        MixinTestSupport.check("refresh clears it again", !back.get(0).running());
        Files.delete(fx.home().resolve(".local/share/applications/org.prismlauncher.PrismLauncher.desktop"));
        Files.writeString(fx.data().resolve("prismlauncher.cfg"), "[General]\n");
        PrismLocator.forgetSession();
        PrismLocator.Candidate beside = PrismLocator.detect(fx.env()).get(0);
        MixinTestSupport.check("a data folder next to the AppImage is found", beside.dataDir().equals(fx.data().toAbsolutePath().normalize()) && beside.dataSource().equals("next to the program"));
        Files.delete(fx.data().resolve("prismlauncher.cfg"));
        Path std = Files.createDirectories(fx.home().resolve(".local/share/PrismLauncher"));
        PrismLocator.forgetSession();
        PrismLocator.Candidate noDesk = PrismLocator.detect(fx.env()).get(0);
        MixinTestSupport.check("standard location when nothing else knows", noDesk.dataDir().equals(std.toAbsolutePath().normalize()) && noDesk.dataSource().equals("standard location"));
        MixinTestSupport.check("a running Prism not on disk is blocked", PrismLocator.detect(fx.env().withProcs(() -> List.of(proc(5, 1, null, fx.home(), "/tmp/.mount_PrismLq/bin/prismlauncher"))))
                .stream().anyMatch(x -> x.blocked() != null && x.blocked().contains("temporary AppImage mount") && x.running()));
        Path nativeDir = fresh("det2");
        Path nbin = prog(nativeDir, "home/PrismLauncher/bin/prismlauncher", binary(31, true, 1, 1, false), true);
        PrismLocator.Env ne = PrismLocator.Env.of("Linux", nativeDir.resolve("home"), nativeDir.resolve("root"), Map.of())
                .withProcs(() -> List.of(proc(9, 1, null, nativeDir, nbin.toString(), "--dir=" + nativeDir.resolve("home/pd"))));
        PrismLocator.Candidate nc = PrismLocator.detect(ne).get(0);
        MixinTestSupport.check("native running binary gets data from the argument", nc.running() && nc.dataDir().equals(nativeDir.resolve("home/pd").toAbsolutePath().normalize()));
    }

    static PrismLocator.Candidate only(PrismLocator.Env env) {
        List<PrismLocator.Candidate> l = PrismLocator.detect(env);
        return l.get(0);
    }

    static void appImagePatchTests() throws Exception {
        RUNS.set(0);
        RUN_CMDS.clear();
        RUN_DIRS.clear();
        Fx fx = appFixture("api", fakeExtract(0, false), PrismProcs.none());
        byte[] imgBytes = Files.readAllBytes(fx.image());
        String perms = Files.getPosixFilePermissions(fx.image()).toString();
        long mtime = Files.getLastModifiedTime(fx.image()).toMillis();
        Pick pk = bundled("0.0.1-test", "26.3").pick(null);
        PrismLocator.Candidate c = only(fx.env());
        MixinTestSupport.check("plan sentence", c.statusLine().startsWith("Will extract the AppImage to ~/Applications/Prism Launcher/PrismLauncher-Vellum/squashfs-root, patch it, add Vellum")
                && c.statusLine().endsWith("The AppImage itself is not changed."));
        Report r = PrismFlow.patch(NOTHING, AGENT, c, pk, fx.env(), PrismFlow.DEFAULTS, Progress.NONE);
        Path pdir = fx.appDir().resolve("PrismLauncher-Vellum");
        Path root = pdir.resolve("squashfs-root");
        MixinTestSupport.eq("the extraction ran once", 1, RUNS.get());
        MixinTestSupport.check("it ran the AppImage's own extraction in a temp folder under our folder", RUN_CMDS.get(0).equals(List.of(fx.image().toAbsolutePath().toString(), "--appimage-extract"))
                && RUN_DIRS.get(0).getParent().equals(pdir.toAbsolutePath()));
        MixinTestSupport.check("the temp folder is gone", Files.list(pdir).noneMatch(p -> p.getFileName().toString().startsWith(".extract-")));
        Path bin = root.resolve("shared/bin/prismlauncher");
        MixinTestSupport.check("extracted program patched", PrismPatcher.status(bin).state() == PrismPatcher.State.PATCHED && Files.isRegularFile(PrismPatcher.backupOf(bin)));
        MixinTestSupport.check("the original AppImage is untouched", java.util.Arrays.equals(imgBytes, Files.readAllBytes(fx.image())) && Files.getPosixFilePermissions(fx.image()).toString().equals(perms)
                && Files.getLastModifiedTime(fx.image()).toMillis() == mtime && !Files.exists(AppImageFlow.backupOf(fx.image())));
        MixinTestSupport.check("client jar placed in the detected data dir and no meta written", !Files.exists(fx.data().resolve("meta"))
                && Files.isRegularFile(fx.data().resolve("libraries/net/vellum/vellum-client/0.0.1-test/vellum-client-0.0.1-test.jar")));
        Path script = fx.appDir().resolve("Prism-Vellum.sh");
        String st = read(script);
        MixinTestSupport.check("script is executable", Files.isExecutable(script));
        MixinTestSupport.check("script execs AppRun with the data dir", st.startsWith("#!/bin/sh\n") && st.contains("exec '" + root.toAbsolutePath() + "/AppRun' -d '" + fx.data().toAbsolutePath() + "' \"$@\"\n")
                && st.contains("--dir="));
        Path desk = fx.home().resolve(".local/share/applications/prism-vellum.desktop");
        DesktopEntries.Entry de = DesktopEntries.parse(desk, read(desk));
        MixinTestSupport.check("desktop entry name, exec, icon and categories", de.name().equals("Prism Launcher (Vellum)") && de.program(fx.home()).equals(script.toAbsolutePath().toString())
                && de.icon().equals("prism-icon") && de.categories().equals("Game;Custom;"));
        var rec = json(pdir.resolve("vellum-appimage.json"));
        MixinTestSupport.check("record fields", rec.get("appImageSha256").equals(hex("SHA-256", imgBytes)) && rec.get("replaced").equals(Boolean.FALSE)
                && rec.get("script").equals(script.toAbsolutePath().toString()) && rec.get("dataDir").equals(fx.data().toAbsolutePath().toString()));
        MixinTestSupport.check("report names what was created", r.text().contains(script.toString()) && r.text().contains(desk.toString()) && r.text().contains("squashfs-root")
                && r.text().contains("Restart it"));
        PrismLocator.Candidate after = only(fx.env());
        MixinTestSupport.check("status patched with start instructions", after.patched() && after.statusLine().startsWith("Patched. Start it with ~/Applications/Prism Launcher/Prism-Vellum.sh"));
        Report r2 = PrismFlow.patch(NOTHING, AGENT, after, pk, fx.env(), PrismFlow.DEFAULTS, Progress.NONE);
        MixinTestSupport.check("second run does not extract again", RUNS.get() == 1 && r2.text().contains("already up to date") && r2.text().contains("Already patched"));
        Report rr = PrismFlow.restore(after);
        MixinTestSupport.check("restore removes the launchers and the extracted copy", !Files.exists(script) && !Files.exists(desk) && !Files.exists(pdir)
                && rr.text().contains("Removed " + script) && rr.text().contains("never modified") && java.util.Arrays.equals(imgBytes, Files.readAllBytes(fx.image())));
        MixinTestSupport.check("status back to not patched", !only(fx.env()).patched());
        fails("restore twice refused", thrown(() -> PrismFlow.restore(after)), "no Vellum patch");

        Fx up = appFixture("apu", fakeExtract(0, false), PrismProcs.none());
        RUNS.set(0);
        PrismFlow.patch(NOTHING, AGENT, only(up.env()), pk, up.env(), PrismFlow.DEFAULTS, Progress.NONE);
        Files.write(up.image(), appImageBytes(2));
        up.image().toFile().setExecutable(true);
        PrismLocator.Candidate stale = only(up.env());
        MixinTestSupport.check("a changed AppImage is reported as an update", stale.status().state() == PrismPatcher.State.PARTIAL && stale.canPatch() && stale.shortStatus().equals("update available")
                && stale.statusLine().startsWith("Prism was updated since the last patch. Patch will redo it"));
        Report ur = PrismFlow.patch(NOTHING, AGENT, stale, pk, up.env(), PrismFlow.DEFAULTS, Progress.NONE);
        MixinTestSupport.check("the extraction and the patch are redone", RUNS.get() == 2 && ur.text().contains("was updated") && only(up.env()).patched()
                && var(json(up.appDir().resolve("PrismLauncher-Vellum/vellum-appimage.json")).get("appImageSha256")).equals(hex("SHA-256", appImageBytes(2))));

        Fx rep = appFixture("apr", fakeExtract(0, false), PrismProcs.none());
        byte[] ob = Files.readAllBytes(rep.image());
        PrismFlow.patch(NOTHING, AGENT, only(rep.env()), pk, rep.env(), new PrismFlow.Options(true, false), Progress.NONE);
        Path backup = AppImageFlow.backupOf(rep.image());
        MixinTestSupport.check("the original was moved aside untouched", java.util.Arrays.equals(ob, Files.readAllBytes(backup)));
        String repl = read(rep.image());
        MixinTestSupport.check("the old name is now a script that starts the patched copy", repl.startsWith("#!/bin/sh") && repl.contains("/squashfs-root/AppRun") && Files.isExecutable(rep.image()));
        MixinTestSupport.check("record says replaced", json(rep.appDir().resolve("PrismLauncher-Vellum/vellum-appimage.json")).get("replaced").equals(Boolean.TRUE));
        PrismLocator.Candidate rc = only(rep.env());
        MixinTestSupport.check("replaced setup shows as patched", rc.patched() && rc.kind() == PrismLocator.Kind.APPIMAGE);
        Report rrep = PrismFlow.restore(rc);
        MixinTestSupport.check("restore puts the AppImage back and removes everything", java.util.Arrays.equals(ob, Files.readAllBytes(rep.image())) && !Files.exists(backup)
                && !Files.exists(rep.appDir().resolve("Prism-Vellum.sh")) && !Files.exists(rep.appDir().resolve("PrismLauncher-Vellum")) && rrep.text().contains("Restored the original AppImage"));

        Fx tam = appFixture("apt", fakeExtract(0, false), PrismProcs.none());
        PrismFlow.patch(NOTHING, AGENT, only(tam.env()), pk, tam.env(), new PrismFlow.Options(true, false), Progress.NONE);
        Files.write(AppImageFlow.backupOf(tam.image()), "tampered".getBytes());
        fails("tampered saved original refused", thrown(() -> PrismFlow.restore(only(tam.env()))), "does not match");
        Files.write(AppImageFlow.backupOf(tam.image()), appImageBytes(1));
        Files.writeString(tam.image(), "#!/bin/sh\necho changed\n");
        fails("a changed script is not replaced", thrown(() -> PrismFlow.restore(only(tam.env()))), "not the script");

        String quoted = AppImageFlow.launcherScript(Path.of("/a b/it's/AppRun"), Path.of("/d'ata"));
        MixinTestSupport.check("script quoting", quoted.contains("exec '/a b/it'\\''s/AppRun' -d '/d'\\''ata' \"$@\""));
        Path run = fresh("cache clear");
        Path cachedIndex = Files.createDirectories(run.resolve("my data/meta/vellummc.github.io/m")).resolve("index.json");
        Path other = Files.createDirectories(run.resolve("my data/meta/net.minecraft")).resolve("index.json");
        Files.writeString(cachedIndex, "x");
        Files.writeString(other, "x");
        Path startSh = run.resolve("start.sh");
        Files.writeString(startSh, AppImageFlow.launcherScript(Path.of("/bin/true"), run.resolve("my data")));
        MixinTestSupport.eq("the script runs", 0, new ProcessBuilder("sh", startSh.toString()).start().waitFor());
        MixinTestSupport.check("the script clears only the Vellum metadata cache", !Files.exists(cachedIndex.getParent().getParent()) && Files.exists(other));
        MixinTestSupport.check("script without a data dir", AppImageFlow.launcherScript(Path.of("/x/AppRun"), null).equals("#!/bin/sh\nexec '/x/AppRun' \"$@\"\n"));

        Fx bad = appFixture("apb", fakeExtract(1, false), PrismProcs.none());
        fails("failed extraction explained", thrown(() -> PrismFlow.patch(NOTHING, AGENT, only(bad.env()), pk, bad.env(), PrismFlow.DEFAULTS, Progress.NONE)), "bad magic");
        MixinTestSupport.check("nothing left after a failed extraction", !Files.exists(bad.appDir().resolve("PrismLauncher-Vellum/squashfs-root"))
                && Files.list(bad.appDir().resolve("PrismLauncher-Vellum")).noneMatch(p -> p.getFileName().toString().startsWith(".extract-")) && !Files.exists(bad.appDir().resolve("Prism-Vellum.sh")));
        Fx slow = appFixture("aps", fakeExtract(0, true), PrismProcs.none());
        fails("timeout explained", thrown(() -> PrismFlow.patch(NOTHING, AGENT, only(slow.env()), pk, slow.env(), PrismFlow.DEFAULTS, Progress.NONE)), "too long");
        Fx plain = appFixture("apn", fakeExtract(0, false), PrismProcs.none());
        Files.write(plain.image(), "not an appimage".getBytes());
        fails("a file that is not an AppImage is refused", thrown(() -> PrismFlow.patch(NOTHING, AGENT, only(plain.env()), pk, plain.env(), PrismFlow.DEFAULTS, Progress.NONE)), "not an AppImage");
        Fx noexec = appFixture("ape", fakeExtract(0, false), PrismProcs.none());
        noexec.image().toFile().setExecutable(false);
        RUNS.set(0);
        fails("a non executable AppImage gets a chmod hint", thrown(() -> PrismFlow.patch(NOTHING, AGENT, only(noexec.env()), pk, noexec.env(), PrismFlow.DEFAULTS, Progress.NONE)), "chmod +x");
        MixinTestSupport.check("and nothing ran", RUNS.get() == 0);
        Fx nodata = appFixture("apd", fakeExtract(0, false), PrismProcs.none());
        Files.delete(nodata.home().resolve(".local/share/applications/org.prismlauncher.PrismLauncher.desktop"));
        Report nd = PrismFlow.patch(NOTHING, AGENT, only(nodata.env()), pk, nodata.env(), PrismFlow.DEFAULTS, Progress.NONE);
        MixinTestSupport.check("without a data dir the AppImage is still patched and the user is told", nd.warnings().size() == 1
                && !read(nodata.appDir().resolve("Prism-Vellum.sh")).contains(" -d "));
    }

    static String var(Object o) {
        return String.valueOf(o);
    }

    static void runningTests() throws Exception {
        RUNS.set(0);
        Pick pk = bundled("0.0.1-test", "26.3").pick(null);
        Fx fx = appFixture("run", fakeExtract(0, false), PrismProcs.none());
        PrismProcs.Reader procs = () -> List.of(proc(10, 1, fx.image(), fx.home(), fx.image().toString(), "-d", fx.data().toString()));
        PrismLocator.Env running = fx.env().withProcs(procs);
        PrismLocator.Candidate c = only(running);
        Throwable[] t = thrown(() -> PrismFlow.patch(NOTHING, AGENT, c, pk, running, PrismFlow.DEFAULTS, Progress.NONE));
        MixinTestSupport.check("running Prism refused with the message", t[0] instanceof PrismRunningException && t[0].getMessage().equals("Prism is running. Close it, then press Patch Prism.") && RUNS.get() == 0);
        Report forced = PrismFlow.patch(NOTHING, AGENT, c, pk, running, new PrismFlow.Options(false, true), Progress.NONE);
        MixinTestSupport.check("force skips the check", RUNS.get() == 1 && forced.text().contains("Prism-Vellum.sh"));
        PrismFlow.restore(only(fx.env()));

        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        Bundled bd = bundled("0.0.1-test", "26.3");
        MixinTestSupport.eq("cli refuses a running Prism with code 3", 3, cli2(out, err, running, bd, "--cli", "prism-patch", "--prism", "auto", "--offline"));
        MixinTestSupport.check("cli message", err.toString().contains("Prism is running. Close it, then press Patch Prism.") && err.toString().contains("--force-running"));
        MixinTestSupport.eq("cli force runs it", 0, cli2(out, err, running, bd, "--cli", "prism-patch", "--prism", "auto", "--offline", "--force-running"));
        MixinTestSupport.check("cli status lists sources and the data dir source", cliOut(running, bd, "--cli", "prism-status").contains("seen: ")
                && cliOut(running, bd, "--cli", "prism-status").contains("(process argument)") && cliOut(running, bd, "--cli", "prism-status").contains("running"));
        out.setLength(0);
        MixinTestSupport.eq("cli restore", 0, cli2(out, err, fx.env(), bd, "--cli", "prism-restore", "--prism", fx.image().toString()));
        MixinTestSupport.check("cli restore says what it removed", out.toString().contains("Removed ") && out.toString().contains("Done."));

        Fx cl = appFixture("cli", fakeExtract(0, false), PrismProcs.none());
        out.setLength(0);
        MixinTestSupport.eq("one click patch through the cli", 0, cli2(out, err, cl.env(), bd, "--cli", "prism-patch", "--prism", "auto", "--offline", "--replace-original"));
        MixinTestSupport.check("replace flag honoured", Files.exists(AppImageFlow.backupOf(cl.image())) && out.toString().contains(".vellum-orig"));
        MixinTestSupport.eq("restore through the cli", 0, cli2(new StringBuilder(), err, cl.env(), bd, "--cli", "prism-restore", "--prism", cl.image().toString()));
        MixinTestSupport.check("original back", !Files.exists(AppImageFlow.backupOf(cl.image())) && AppImageFlow.isAppImage(cl.image()));
        MixinTestSupport.check("usage documents the exit codes", Cli.usage().contains("3 Prism is running"));
    }

    static void extractedRunningTests() throws Exception {
        RUNS.set(0);
        PrismLocator.forgetSession();
        Pick pk = bundled("0.0.1-test", "26.3").pick(null);
        Fx fx = appFixture("xrun", fakeExtract(0, false), PrismProcs.none());
        PrismFlow.patch(NOTHING, AGENT, only(fx.env()), pk, fx.env(), PrismFlow.DEFAULTS, Progress.NONE);
        Path bin = fx.appDir().resolve("PrismLauncher-Vellum/squashfs-root/shared/bin/prismlauncher");
        PrismProcs.Reader procs = () -> List.of(proc(12, 1, bin, fx.home(), bin.toString(), "-d", fx.data().toString()));
        PrismLocator.Env running = fx.env().withProcs(procs);
        PrismLocator.Candidate c = only(running);
        MixinTestSupport.check("the extracted copy counts as the AppImage running", c.kind() == PrismLocator.Kind.APPIMAGE && c.running());
        MixinTestSupport.check("a chosen AppImage sees it too", PrismLocator.choose(running, fx.image()).running());
        Throwable[] p = thrown(() -> PrismFlow.patch(NOTHING, AGENT, c, pk, running, PrismFlow.DEFAULTS, Progress.NONE));
        MixinTestSupport.check("patch refused while the copy runs", p[0] instanceof PrismRunningException);
        Throwable[] r = thrown(() -> PrismFlow.restore(c));
        MixinTestSupport.check("restore refused while the copy runs", r[0] instanceof PrismRunningException
                && r[0].getMessage().equals("Prism is running. Close it, then press Restore original.") && Files.exists(bin));
        PrismFlow.restore(only(fx.env()));
        PrismLocator.forgetSession();
    }

    static String cliOut(PrismLocator.Env env, Bundled bd, String... args) {
        StringBuilder out = new StringBuilder();
        cli2(out, new StringBuilder(), env, bd, args);
        return out.toString();
    }


    static byte[] applySet(byte[] orig, List<PrismPatchSet.Target> set) {
        byte[] out = orig.clone();
        for (PrismPatchSet.Target t : set) {
            for (int pos : PrismPatcher.find(orig, t.old())) {
                java.util.Arrays.fill(out, pos, pos + t.old().length, (byte) 0);
                System.arraycopy(t.replacement(), 0, out, pos, t.replacement().length);
            }
        }
        return out;
    }

    static void legacyInstall(Path f, byte[] orig) throws Exception {
        byte[] old = applySet(orig, PrismPatchSet.legacy());
        Files.write(PrismPatcher.backupOf(f), orig);
        Files.write(f, old);
        Map<String, Object> rec = new java.util.LinkedHashMap<>();
        rec.put("formatVersion", 1L);
        rec.put("file", f.getFileName().toString());
        rec.put("originalSha256", hex("SHA-256", orig));
        rec.put("patchedSha256", hex("SHA-256", old));
        rec.put("installerVersion", "old");
        rec.put("time", "2026-01-01T00:00:00Z");
        rec.put("patches", List.of());
        Files.writeString(PrismPatcher.recordOf(f), toJson(rec));
    }

    static String toJson(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var e : m.entrySet()) {
            sb.append(first ? "" : ",").append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            sb.append(v instanceof String x ? "\"" + x + "\"" : v instanceof List ? "[]" : String.valueOf(v));
            first = false;
        }
        return sb.append("}").toString();
    }

    static void outdatedTests() throws Exception {
        byte[] orig = binary(41, true, 1, 1, true);
        Path f = prog(fresh("old"), "prismlauncher", orig, true);
        legacyInstall(f, orig);
        PrismPatcher.Status st = PrismPatcher.status(f);
        MixinTestSupport.check("a program patched with the old set is recognised", st.state() == PrismPatcher.State.OUTDATED && st.summary().equals("Patched (older version), update available"));
        MixinTestSupport.check("the old uid is there", new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1).contains("net.vellum"));
        PrismPatcher.Result r = PrismPatcher.patch(f, "9.9");
        byte[] now = Files.readAllBytes(f);
        MixinTestSupport.check("the update applies the new set to the saved original", r.changed() && java.util.Arrays.equals(now, applySet(orig, PrismPatchSet.standard()))
                && PrismPatcher.status(f).state() == PrismPatcher.State.PATCHED && new String(now, StandardCharsets.ISO_8859_1).contains("//vellummc.github.io/m")
                && !new String(now, StandardCharsets.ISO_8859_1).contains("net.vellum"));
        MixinTestSupport.check("the backup is untouched", java.util.Arrays.equals(orig, Files.readAllBytes(PrismPatcher.backupOf(f))));
        var rec = json(PrismPatcher.recordOf(f));
        MixinTestSupport.check("record carries the patch set and the new hash", rec.get("patchSet").equals((long) PrismPatchSet.CURRENT) && rec.get("patchedSha256").equals(hex("SHA-256", now)) && rec.get("originalSha256").equals(hex("SHA-256", orig)));
        PrismPatcher.restore(f);
        MixinTestSupport.check("restore after the update gives the original", java.util.Arrays.equals(orig, Files.readAllBytes(f)));

        Path g = prog(fresh("old"), "prismlauncher", orig, true);
        legacyInstall(g, orig);
        Files.delete(PrismPatcher.backupOf(g));
        fails("an old patch without its backup cannot be updated", thrown(() -> PrismPatcher.patch(g, "1")), "backup is missing");
        Path h = prog(fresh("old"), "prismlauncher", orig, true);
        legacyInstall(h, orig);
        Files.write(PrismPatcher.backupOf(h), "x".getBytes());
        fails("a tampered backup stops the update", thrown(() -> PrismPatcher.patch(h, "1")), "does not match");
        Path k = prog(fresh("old"), "prismlauncher", orig, true);
        legacyInstall(k, orig);
        byte[] changed = Files.readAllBytes(k);
        changed[5] ^= 1;
        Files.write(k, changed);
        MixinTestSupport.check("a changed old program is not classified as outdated update source", PrismPatcher.status(k).state() == PrismPatcher.State.OUTDATED);
        fails("a changed old program is not updated", thrown(() -> PrismPatcher.patch(k, "1")), "not the version this installer patched");

        RUNS.set(0);
        Pick pk = bundled("0.0.1-test", "26.3").pick(null);
        Fx fx = appFixture("aold", fakeExtract(0, false), PrismProcs.none());
        PrismFlow.patch(NOTHING, AGENT, only(fx.env()), pk, fx.env(), PrismFlow.DEFAULTS, Progress.NONE);
        Path bin = fx.appDir().resolve("PrismLauncher-Vellum/squashfs-root/shared/bin/prismlauncher");
        byte[] extractedOrig = Files.readAllBytes(PrismPatcher.backupOf(bin));
        Files.delete(bin);
        Files.delete(PrismPatcher.backupOf(bin));
        Files.delete(PrismPatcher.recordOf(bin));
        Files.write(bin, extractedOrig);
        legacyInstall(bin, extractedOrig);
        PrismLocator.Candidate c = only(fx.env());
        MixinTestSupport.check("an AppImage patched the old way shows the update", c.status().state() == PrismPatcher.State.OUTDATED && c.canPatch()
                && c.shortStatus().equals("older patch, update available") && c.statusLine().startsWith("Patched (older version), update available. Patch will redo it"));
        Report rep = PrismFlow.patch(NOTHING, AGENT, c, pk, fx.env(), PrismFlow.DEFAULTS, Progress.NONE);
        MixinTestSupport.check("the extraction and patch are redone in the same folder", RUNS.get() == 2 && rep.text().contains("older version of this installer") && only(fx.env()).patched()
                && new String(Files.readAllBytes(bin), StandardCharsets.ISO_8859_1).contains("//vellummc.github.io/m"));
    }

    static void uidPatternTests() throws Exception {
        String old = PrismPatchSet.UID_PATTERN;
        String now = PrismPatchSet.UID_PATTERN_PATCHED;
        MixinTestSupport.eq("uid patterns have the same length", old.length(), now.length());
        var rx = java.util.regex.Pattern.compile(now);
        MixinTestSupport.check("the site uid and normal uids are accepted", rx.matcher(PrismPatchSet.SITE_UID).matches()
                && rx.matcher("net.minecraft").matches() && rx.matcher("net.fabricmc.fabric-loader").matches() && rx.matcher("org.lwjgl3").matches());
        MixinTestSupport.check("spaces and empty segments are still refused", !rx.matcher("a b").matches() && !rx.matcher("a..b").matches()
                && !rx.matcher("").matches());

        byte[] base = binary(43, true, 1, 1, true);
        byte[] wide = old.getBytes(StandardCharsets.UTF_16LE);
        byte[] orig = java.util.Arrays.copyOf(base, base.length + wide.length + 4);
        System.arraycopy(wide, 0, orig, base.length + 2, wide.length);
        Path f = prog(fresh("uid"), "prismlauncher", orig, true);
        PrismPatcher.patch(f, "9.9");
        byte[] out = Files.readAllBytes(f);
        MixinTestSupport.eq("the wide literal is replaced in place", now,
                new String(out, base.length + 2, wide.length, StandardCharsets.UTF_16LE));
        MixinTestSupport.check("patched with the pattern", PrismPatcher.status(f).state() == PrismPatcher.State.PATCHED);
        PrismPatcher.restore(f);
        MixinTestSupport.check("restore undoes the wide literal", java.util.Arrays.equals(orig, Files.readAllBytes(f)));

        List<PrismPatchSet.Target> two = PrismPatchSet.standard().stream().filter(t -> !t.wide()).toList();
        byte[] previous = applySet(orig, two);
        Files.write(PrismPatcher.backupOf(f), orig);
        Files.write(f, previous);
        Files.writeString(PrismPatcher.recordOf(f), toJson(Map.of("formatVersion", 1L, "patchSet", 2L, "file", "prismlauncher",
                "originalSha256", hex("SHA-256", orig), "patchedSha256", hex("SHA-256", previous), "installerVersion", "old",
                "time", "2026-01-01T00:00:00Z", "patches", List.of())));
        MixinTestSupport.check("patch set 2 shows an update", PrismPatcher.status(f).state() == PrismPatcher.State.OUTDATED);
        PrismPatcher.patch(f, "9.9");
        MixinTestSupport.check("the update adds the pattern", java.util.Arrays.equals(applySet(orig, PrismPatchSet.standard()), Files.readAllBytes(f)));
    }

    static void gameEntryTests() throws Exception {
        Path home = fresh("entry");
        PrismLocator.Env env = PrismLocator.Env.of("Linux", home, home.resolve("root"), Map.of());
        Report r = new Report();
        byte[] png = {1, 2, 3};
        vellum.installer.GameEntry.install(env, r, png);
        Path entry = home.resolve(".local/share/applications/net.vellum.game.desktop");
        Path icon = home.resolve(".local/share/vellum/net.vellum.game.png");
        MixinTestSupport.check("the game entry names the app ID and its icon", read(entry).contains("StartupWMClass=net.vellum.game\n")
                && read(entry).contains("Icon=" + icon + "\n") && read(entry).contains("NoDisplay=true")
                && java.util.Arrays.equals(png, Files.readAllBytes(icon)) && r.written().size() == 2);
        vellum.installer.GameEntry.install(env, r, png);
        MixinTestSupport.eq("writing it again changes nothing", 2, r.written().size());
        Files.writeString(entry, read(entry) + "Comment=mine\n");
        vellum.installer.GameEntry.remove(env, r);
        MixinTestSupport.check("an edited entry is kept", Files.exists(entry) && Files.exists(icon));
        Files.delete(entry);
        vellum.installer.GameEntry.install(env, r, png);
        vellum.installer.GameEntry.remove(env, r);
        MixinTestSupport.check("remove deletes both files", !Files.exists(entry) && !Files.exists(icon));
        Path other = fresh("entryw");
        vellum.installer.GameEntry.install(PrismLocator.Env.of("Windows 11", other, other.resolve("root"), Map.of()), r, png);
        MixinTestSupport.check("nothing is written on other systems", !Files.exists(other.resolve(".local")));
    }

    static void stickyTests() throws Exception {
        PrismLocator.forgetSession();
        Fx fx = appFixture("sticky", PrismProcs.noRunner(), PrismProcs.none());
        Files.delete(fx.home().resolve(".local/share/applications/org.prismlauncher.PrismLauncher.desktop"));
        Files.delete(fx.data());
        Path procData = Files.createDirectories(fx.home().resolve("elsewhere/pdata"));
        PrismProcs.Reader procs = () -> List.of(proc(10, 1, fx.image(), fx.home(), fx.image().toString(), "-d", procData.toString()));
        PrismLocator.Candidate seen = PrismLocator.detect(fx.env().withProcs(procs)).get(0);
        MixinTestSupport.check("process evidence", seen.dataDir().equals(procData.toAbsolutePath().normalize()) && seen.dataSource().equals("process argument"));
        PrismLocator.Candidate later = PrismLocator.detect(fx.env()).get(0);
        MixinTestSupport.check("the data folder is remembered after the process ends", later.dataDir().equals(procData.toAbsolutePath().normalize())
                && later.dataSource().equals("process argument (remembered)") && !later.running());
        Path desk = Files.createDirectories(fx.home().resolve(".local/share/applications")).resolve("org.prismlauncher.PrismLauncher.desktop");
        Path other = Files.createDirectories(fx.home().resolve("elsewhere/ddata"));
        Files.writeString(desk, "[Desktop Entry]\nName=Prism\nExec=\"" + fx.image() + "\" -d \"" + other + "\"\n");
        PrismLocator.Candidate both = PrismLocator.detect(fx.env()).get(0);
        MixinTestSupport.check("a process argument still beats the desktop entry from memory", both.dataDir().equals(procData.toAbsolutePath().normalize()));
        PrismLocator.forgetSession();
        PrismLocator.Candidate fresh = PrismLocator.detect(fx.env()).get(0);
        MixinTestSupport.check("without memory the desktop entry wins", fresh.dataDir().equals(other.toAbsolutePath().normalize()) && fresh.dataSource().equals("desktop entry"));
        Files.delete(desk);
        PrismLocator.forgetSession();
        MixinTestSupport.check("no evidence at all means no data folder and a clear status line", PrismLocator.detect(fx.env()).get(0).dataDir() == null
                && PrismLocator.detect(fx.env()).get(0).statusLine().contains("No data folder was found, so the launcher will use Prism's default data folder."));
        Path userData = Files.createDirectories(fx.appDir().resolve("UserData/instances"));
        Path nhome = fresh("stickyn");
        Path nativeProg = prog(nhome, "PrismLauncher/bin/prismlauncher", binary(51, true, 1, 1, false), true);
        Path binDir = nativeProg.getParent();
        Files.createDirectories(binDir.resolve("data/instances"));
        PrismLocator.Env ne = PrismLocator.Env.of("Linux", nhome, Files.createDirectories(nhome.getParent().resolve("rootn")), Map.of());
        PrismLocator.Candidate nc = PrismLocator.detect(ne).stream().filter(x -> x.program().equals(nativeProg.toAbsolutePath().normalize())).findFirst().orElse(null);
        MixinTestSupport.check("a data folder next to a native program is found", nc != null && nc.dataDir().equals(binDir.resolve("data").toAbsolutePath().normalize()) && nc.dataSource().equals("next to the program"));
        Fx nodata = appFixture("sticky2", fakeExtract(0, false), PrismProcs.none());
        Files.delete(nodata.home().resolve(".local/share/applications/org.prismlauncher.PrismLauncher.desktop"));
        Files.delete(nodata.data());
        PrismLocator.forgetSession();
        Report rr = PrismFlow.patch(NOTHING, AGENT, only(nodata.env()), bundled("0.0.1-test", "26.3").pick(null), nodata.env(), PrismFlow.DEFAULTS, Progress.NONE);
        MixinTestSupport.check("patching without a data folder warns loudly", rr.warnings().size() == 1 && rr.warnings().get(0).contains("default data folder")
                && rr.summaryText().contains("default one"));
        PrismLocator.forgetSession();
    }

    static void realBinaryTest() throws Exception {
        String given = System.getenv("VELLUM_TEST_PRISM_BINARY");
        Path real = given == null || given.isBlank() ? null : Path.of(given);
        if (real == null || !Files.isRegularFile(real)) {
            System.out.println("SKIP real Prism binary not present");
            return;
        }
        Path copy = fresh("real").resolve("prismlauncher");
        Files.copy(real, copy);
        byte[] before = Files.readAllBytes(copy);
        PrismPatcher.Result result = PrismPatcher.patch(copy, "test");
        byte[] after = Files.readAllBytes(copy);
        MixinTestSupport.check("real binary: patched", PrismPatcher.status(copy).state() == PrismPatcher.State.PATCHED);
        String latin = new String(after, StandardCharsets.ISO_8859_1);
        MixinTestSupport.check("real binary: LiteLoader is left as it was", latin.contains("\0com.mumfrey.liteloader\0") && latin.contains("\0LiteLoader\0"));
        MixinTestSupport.check("real binary: two segments are appended", after.length == ((before.length + 0xfff) & ~0xfff) + 0x2000
                && result.lines().stream().anyMatch(l -> l.startsWith("Added Vellum as its own mod loader")));
        fails("real binary: it is not injected twice", thrown(() -> vellum.installer.PrismInject.apply(after)), "already");
        Path old = fresh("realold").resolve("prismlauncher");
        legacyInstall(Files.write(old, before), before);
        MixinTestSupport.check("real binary: the older patch is offered an update", PrismPatcher.status(old).state() == PrismPatcher.State.OUTDATED);
        PrismPatcher.patch(old, "test");
        MixinTestSupport.check("real binary: the update matches a fresh patch", java.util.Arrays.equals(after, Files.readAllBytes(old)));
        byte[] changed = before.clone();
        changed[0x7c3607] ^= 1;
        fails("real binary: a different layout is refused", thrown(() -> vellum.installer.PrismInject.apply(changed)), "differs");
        PrismPatcher.restore(copy);
        MixinTestSupport.check("real binary: restore is byte identical", java.util.Arrays.equals(before, Files.readAllBytes(copy)));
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
            MixinTestSupport.run("patcher", () -> {
                patcherTests();
                return null;
            });
            MixinTestSupport.run("locator", () -> {
                locatorTests();
                return null;
            });
            MixinTestSupport.run("prism meta", () -> {
                prismMetaTests();
                return null;
            });
            MixinTestSupport.run("prism flow", () -> {
                flowTests();
                return null;
            });
            MixinTestSupport.run("procs", () -> {
                procTests();
                return null;
            });
            MixinTestSupport.run("desktop", () -> {
                desktopTests();
                return null;
            });
            MixinTestSupport.run("detection", () -> {
                detectionTests();
                return null;
            });
            MixinTestSupport.run("appimage", () -> {
                appImagePatchTests();
                return null;
            });
            MixinTestSupport.run("outdated", () -> {
                outdatedTests();
                return null;
            });
            MixinTestSupport.run("extracted running", () -> {
                extractedRunningTests();
                return null;
            });
            MixinTestSupport.run("uid pattern", () -> {
                uidPatternTests();
                return null;
            });
            MixinTestSupport.run("game entry", () -> {
                gameEntryTests();
                return null;
            });
            MixinTestSupport.run("sticky", () -> {
                stickyTests();
                return null;
            });
            MixinTestSupport.run("running", () -> {
                runningTests();
                return null;
            });
            MixinTestSupport.run("real binary", () -> {
                realBinaryTest();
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
