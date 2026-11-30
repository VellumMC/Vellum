import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import vellum.auto.Packs;
import vellum.pack.HostPolicy;
import vellum.pack.Mrpack;
import vellum.pack.PackInstaller;

public class MrpackTest {
    static HttpServer server;
    static String base;
    static final Map<String, byte[]> served = new ConcurrentHashMap<>();
    static final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    static final Map<String, Integer> failFirst = new ConcurrentHashMap<>();
    static final List<String> agents = new ArrayList<>();
    static final HostPolicy LOCAL = HostPolicy.of(true, "127.0.0.1");

    static String hex(String alg, byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(alg).digest(data));
    }

    static byte[] zip(Map<String, byte[]> entries) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (var e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    static String file(String path, byte[] data, String url, String env) throws Exception {
        return fileRaw(path, hex("SHA-512", data), hex("SHA-1", data), data.length, "[\"" + url + "\"]", env);
    }

    static String fileRaw(String path, String sha512, String sha1, long size, String downloads, String env) {
        return "{\"path\":\"" + path + "\",\"hashes\":{\"sha1\":\"" + sha1 + "\",\"sha512\":\"" + sha512 + "\"},"
                + (env == null ? "" : "\"env\":" + env + ",") + "\"downloads\":" + downloads + ",\"fileSize\":" + size + "}";
    }

    static String index(String name, String version, String deps, String... files) {
        return "{\"formatVersion\":1,\"game\":\"minecraft\",\"versionId\":\"" + version + "\",\"name\":\"" + name
                + "\",\"summary\":\"A pack\",\"files\":[" + String.join(",", files) + "],\"dependencies\":" + deps + "}";
    }

    static final String FABRIC = "{\"minecraft\":\"1.21.1\",\"fabric-loader\":\"0.16.9\"}";

    static Path write(Path dir, String name, Map<String, byte[]> entries) throws Exception {
        Path p = dir.resolve(name);
        Files.write(p, zip(entries));
        return p;
    }

    static Map<String, byte[]> entries(String idx, Object... more) {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("modrinth.index.json", b(idx));
        for (int i = 0; i < more.length; i += 2) {
            m.put((String) more[i], (byte[]) more[i + 1]);
        }
        return m;
    }

    static String url(String name) {
        return base + "/f/" + name;
    }

    static byte[] serve(String name, String content) {
        byte[] d = b(content);
        served.put(name, d);
        return d;
    }

    static boolean rejects(String name, Path zip, String fragment) {
        try {
            Mrpack.open(zip, LOCAL);
            MixinTestSupport.check(name, false);
            return false;
        } catch (IllegalArgumentException e) {
            boolean ok = fragment == null || e.getMessage().contains(fragment);
            if (!ok) {
                System.out.println("  message: " + e.getMessage());
            }
            MixinTestSupport.check(name, ok);
            return ok;
        } catch (Exception e) {
            MixinTestSupport.check(name + " threw " + e, false);
            return false;
        }
    }

    static List<String> listAll(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return List.of();
        }
        try (var s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString()).sorted().toList();
        }
    }

    static PackInstaller installer(Path root) {
        return new PackInstaller(root, LOCAL, "vellum-loader/test");
    }

    static final PackInstaller.Progress QUIET = (m, f) -> {
    };

    public static void main(String[] args) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/f/", ex -> {
            String name = ex.getRequestURI().getPath().substring(3);
            synchronized (agents) {
                agents.add(ex.getRequestHeaders().getFirst("User-Agent"));
            }
            int n = hits.computeIfAbsent(name, k -> new AtomicInteger()).incrementAndGet();
            byte[] d = served.get(name);
            if (name.startsWith("redir-")) {
                ex.getResponseHeaders().add("Location", "http://localhost:" + server.getAddress().getPort() + "/f/" + name.substring(6));
                ex.sendResponseHeaders(302, -1);
            } else if (name.startsWith("hop-")) {
                ex.getResponseHeaders().add("Location", "/f/" + name.substring(4));
                ex.sendResponseHeaders(302, -1);
            } else if (d == null) {
                ex.sendResponseHeaders(404, -1);
            } else if (n <= failFirst.getOrDefault(name, 0)) {
                ex.sendResponseHeaders(500, -1);
            } else {
                ex.sendResponseHeaders(200, d.length);
                ex.getResponseBody().write(d);
            }
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        Path tmp = Files.createTempDirectory("mrpack");
        try {
            run(tmp);
        } finally {
            server.stop(0);
        }
        System.exit(MixinTestSupport.finish());
    }

    static void run(Path tmp) throws Exception {
        byte[] sodium = serve("sodium.jar", "sodium-bytes");
        byte[] lithium = serve("lithium.jar", "lithium-bytes");
        byte[] pack1 = serve("pack1.zip", "resourcepack");
        byte[] clientOnly = serve("iris.jar", "iris-bytes");
        byte[] serverOnly = serve("spark.jar", "spark-bytes");

        String idx = index("Demo Pack", "1.0.0", FABRIC,
                file("mods/sodium.jar", sodium, url("sodium.jar"), "{\"client\":\"required\",\"server\":\"required\"}"),
                file("mods/lithium.jar", lithium, url("lithium.jar"), null),
                file("resourcepacks/pack1.zip", pack1, url("pack1.zip"), null),
                file("mods/iris.jar", clientOnly, url("iris.jar"), "{\"client\":\"required\",\"server\":\"unsupported\"}"),
                file("mods/spark.jar", serverOnly, url("spark.jar"), "{\"client\":\"unsupported\",\"server\":\"required\"}"));
        Path good = write(tmp, "good.mrpack", entries(idx,
                "overrides/config/sodium.json", b("{\"common\":1}"),
                "overrides/options.txt", b("ignored"),
                "overrides/config/deep/x.toml", b("x=1"),
                "client-overrides/config/client.toml", b("c=1"),
                "server-overrides/config/server.toml", b("s=1"),
                "overrides/mods/extra.jar", b("extra")));

        Mrpack mp = Mrpack.open(good, LOCAL);
        MixinTestSupport.eq("name parsed", "Demo Pack", mp.name());
        MixinTestSupport.eq("version parsed", "1.0.0", mp.versionId());
        MixinTestSupport.eq("minecraft parsed", "1.21.1", mp.minecraft());
        MixinTestSupport.eq("loader named", "fabric", mp.loader());
        MixinTestSupport.eq("loader version", "0.16.9", mp.loaderVersion());
        MixinTestSupport.eq("five files parsed", 5, mp.files().size());
        MixinTestSupport.eq("client side skips the server only file", List.of("mods/sodium.jar", "mods/lithium.jar",
                "resourcepacks/pack1.zip", "mods/iris.jar"), mp.forSide(Mrpack.Side.CLIENT).stream().map(Mrpack.Entry::path).toList());
        MixinTestSupport.eq("server side skips the client only file", List.of("mods/sodium.jar", "mods/lithium.jar",
                "resourcepacks/pack1.zip", "mods/spark.jar"), mp.forSide(Mrpack.Side.SERVER).stream().map(Mrpack.Entry::path).toList());
        MixinTestSupport.eq("missing env means required", "required", mp.files().get(1).client());

        for (String l : new String[]{"quilt-loader", "forge", "neoforge"}) {
            Path q = write(tmp, "l-" + l + ".mrpack", entries(index("L", "1", "{\"minecraft\":\"1.20.1\",\"" + l + "\":\"9.9\"}",
                    file("mods/sodium.jar", sodium, url("sodium.jar"), null))));
            MixinTestSupport.eq("dependency " + l + " maps to a loader", l.replace("-loader", ""), Mrpack.open(q, LOCAL).loader());
        }

        Path root = tmp.resolve("packs");
        List<String> progress = new ArrayList<>();
        double[] last = {-1};
        boolean[] monotonic = {true};
        PackInstaller.Result r = installer(root).install(mp, Mrpack.Side.CLIENT, new PackInstaller.Source("AANobbMI", "IJr5fNrE"),
                (m, f) -> {
                    synchronized (progress) {
                        progress.add(m);
                        if (f > 1.0 || f < 0) {
                            monotonic[0] = false;
                        }
                        last[0] = f;
                    }
                }, new AtomicBoolean());
        Path dir = r.dir();
        MixinTestSupport.eq("id is stable", PackInstaller.idFor("Demo Pack", "1.0.0"), r.id());
        MixinTestSupport.check("id differs per version", !PackInstaller.idFor("Demo Pack", "1.0.1").equals(r.id()));
        MixinTestSupport.check("id looks like a pack id", r.id().matches("[0-9a-f]{16}"));
        MixinTestSupport.eq("client install files", List.of("config/client.toml", "config/deep/x.toml", "config/sodium.json",
                "mods/extra.jar", "mods/iris.jar", "mods/lithium.jar", "mods/sodium.jar", "pack.json", "resourcepacks/pack1.zip"), listAll(dir));
        MixinTestSupport.eq("downloaded count", 4, r.downloaded());
        MixinTestSupport.eq("override count", 4, r.overrides());
        MixinTestSupport.eq("file content", "sodium-bytes", Files.readString(dir.resolve("mods/sodium.jar")));
        MixinTestSupport.eq("override content", "{\"common\":1}", Files.readString(dir.resolve("config/sodium.json")));
        MixinTestSupport.check("options.txt outside the allowed folders is not extracted", !Files.exists(dir.resolve("options.txt")));
        MixinTestSupport.check("server override ignored on client", !Files.exists(dir.resolve("config/server.toml")));
        MixinTestSupport.check("progress reported and ends at one", !progress.isEmpty() && last[0] == 1.0 && monotonic[0]);
        MixinTestSupport.check("download requests carry the given user agent", agents.stream().allMatch("vellum-loader/test"::equals));
        MixinTestSupport.eq("staging folder removed", List.of(r.id()), Files.list(root).map(p -> p.getFileName().toString()).toList());

        Map<String, Object> meta = Packs.meta(dir);
        MixinTestSupport.eq("pack.json name", "Demo Pack", meta.get("name"));
        MixinTestSupport.eq("pack.json source", "modrinth", meta.get("source"));
        MixinTestSupport.eq("pack.json project", "AANobbMI", meta.get("project"));
        MixinTestSupport.eq("pack.json version", "IJr5fNrE", meta.get("version"));
        MixinTestSupport.eq("pack.json loader", "fabric", meta.get("loader"));
        MixinTestSupport.eq("pack.json minecraft", "1.21.1", meta.get("minecraft"));
        MixinTestSupport.eq("pack.json servers is an empty list", List.of(), meta.get("servers"));
        Packs.record(dir, "Demo Pack", "play.example.org:25565");
        Map<String, Object> after = Packs.meta(dir);
        MixinTestSupport.eq("Packs.record keeps the modrinth keys", "modrinth", after.get("source"));
        MixinTestSupport.eq("Packs.record adds the server", List.of("play.example.org:25565"), after.get("servers"));
        PackInstaller.Result again = installer(root).install(mp, Mrpack.Side.CLIENT, new PackInstaller.Source("AANobbMI", "IJr5fNrE"),
                QUIET, new AtomicBoolean());
        MixinTestSupport.eq("reinstall keeps recorded servers", List.of("play.example.org:25565"), Packs.meta(again.dir()).get("servers"));

        PackInstaller.Result srv = installer(tmp.resolve("srvpacks")).install(mp, Mrpack.Side.SERVER, PackInstaller.Source.NONE, QUIET,
                new AtomicBoolean());
        MixinTestSupport.eq("server install files", List.of("config/deep/x.toml", "config/server.toml", "config/sodium.json",
                "mods/extra.jar", "mods/lithium.jar", "mods/spark.jar", "mods/sodium.jar", "pack.json", "resourcepacks/pack1.zip").stream()
                .sorted().toList(), listAll(srv.dir()));

        byte[] sodium2 = serve("sodium2.jar", "sodium-two");
        String idx2 = index("Demo Pack", "1.0.0", FABRIC,
                file("mods/sodium.jar", sodium2, url("sodium2.jar"), null),
                file("mods/lithium.jar", lithium, url("lithium.jar"), null));
        Path updated = write(tmp, "updated.mrpack", entries(idx2, "overrides/config/sodium.json", b("{\"common\":2}")));
        PackInstaller.Result up = installer(root).install(Mrpack.open(updated, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE,
                QUIET, new AtomicBoolean());
        MixinTestSupport.eq("reinstall lands in the same folder", dir, up.dir());
        MixinTestSupport.eq("stale files removed", List.of("config/sodium.json", "mods/lithium.jar", "mods/sodium.jar", "pack.json"),
                listAll(dir));
        MixinTestSupport.eq("removed count", 5, up.removed());
        MixinTestSupport.check("emptied folders pruned", !Files.exists(dir.resolve("config/deep")) && !Files.exists(dir.resolve("resourcepacks")));
        MixinTestSupport.eq("changed file replaced", "sodium-two", Files.readString(dir.resolve("mods/sodium.jar")));
        MixinTestSupport.eq("override replaced", "{\"common\":2}", Files.readString(dir.resolve("config/sodium.json")));
        Files.writeString(dir.resolve("mods/user-added.jar"), "mine");
        installer(root).install(Mrpack.open(updated, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
        MixinTestSupport.check("files the pack never owned are left alone", Files.exists(dir.resolve("mods/user-added.jar")));

        Path badRoot = tmp.resolve("badpacks");
        String zeros = "0".repeat(128);
        Path badHash = write(tmp, "badhash.mrpack", entries(index("Bad", "1", FABRIC,
                file("mods/sodium.jar", sodium, url("sodium.jar"), null),
                fileRaw("mods/lithium.jar", zeros, hex("SHA-1", lithium), lithium.length, "[\"" + url("lithium.jar") + "\"]", null))));
        hits.clear();
        try {
            installer(badRoot).install(Mrpack.open(badHash, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
            MixinTestSupport.check("bad sha512 rejected", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("bad sha512 rejected", e.getMessage().contains("lithium.jar") && e.getMessage().contains("sha512"));
        }
        MixinTestSupport.eq("nothing left after a bad hash", List.of(), listAll(badRoot));
        MixinTestSupport.check("no stray folders after a bad hash", !Files.exists(badRoot) || Files.list(badRoot).findAny().isEmpty());
        MixinTestSupport.eq("a bad download is tried three times", 3, hits.get("lithium.jar").get());

        Path badSha1 = write(tmp, "badsha1.mrpack", entries(index("Bad", "2", FABRIC,
                fileRaw("mods/sodium.jar", hex("SHA-512", sodium), "1".repeat(40), sodium.length, "[\"" + url("sodium.jar") + "\"]", null))));
        try {
            installer(badRoot).install(Mrpack.open(badSha1, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
            MixinTestSupport.check("bad sha1 rejected", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("bad sha1 rejected", e.getMessage().contains("sha1"));
        }
        Path badSize = write(tmp, "badsize.mrpack", entries(index("Bad", "3", FABRIC,
                fileRaw("mods/sodium.jar", hex("SHA-512", sodium), hex("SHA-1", sodium), sodium.length + 5, "[\"" + url("sodium.jar") + "\"]", null))));
        try {
            installer(badRoot).install(Mrpack.open(badSize, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
            MixinTestSupport.check("wrong size rejected", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("wrong size rejected", e.getMessage().contains("bytes"));
        }
        Path tiny = write(tmp, "tiny.mrpack", entries(index("Bad", "4", FABRIC,
                fileRaw("mods/sodium.jar", hex("SHA-512", sodium), hex("SHA-1", sodium), 3, "[\"" + url("sodium.jar") + "\"]", null))));
        try {
            installer(badRoot).install(Mrpack.open(tiny, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
            MixinTestSupport.check("oversize body rejected", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("oversize body rejected", e.getMessage().contains("larger"));
        }
        MixinTestSupport.eq("nothing left after the other failures", List.of(), listAll(badRoot));

        failFirst.put("sodium.jar", 2);
        hits.clear();
        Path flaky = write(tmp, "flaky.mrpack", entries(index("Flaky", "1", FABRIC, file("mods/sodium.jar", sodium, url("sodium.jar"), null))));
        PackInstaller.Result fr = installer(tmp.resolve("flakypacks")).install(Mrpack.open(flaky, LOCAL), Mrpack.Side.CLIENT,
                PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
        MixinTestSupport.check("two failures are retried", Files.exists(fr.dir().resolve("mods/sodium.jar")) && hits.get("sodium.jar").get() == 3);
        failFirst.put("sodium.jar", 3);
        hits.clear();
        try {
            installer(tmp.resolve("flaky2")).install(Mrpack.open(flaky, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET,
                    new AtomicBoolean());
            MixinTestSupport.check("three failures give up", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("three failures give up", hits.get("sodium.jar").get() == 3 && e.getMessage().contains("500"));
        }
        failFirst.clear();

        Path mirror = write(tmp, "mirror.mrpack", entries(index("Mirror", "1", FABRIC,
                fileRaw("mods/sodium.jar", hex("SHA-512", sodium), hex("SHA-1", sodium), sodium.length,
                        "[\"" + url("missing.jar") + "\",\"" + url("sodium.jar") + "\"]", null))));
        PackInstaller.Result mr = installer(tmp.resolve("mirrorpacks")).install(Mrpack.open(mirror, LOCAL), Mrpack.Side.CLIENT,
                PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
        MixinTestSupport.check("a later download url is tried after a failure", Files.exists(mr.dir().resolve("mods/sodium.jar")));

        Path hop = write(tmp, "hop.mrpack", entries(index("Hop", "1", FABRIC, file("mods/sodium.jar", sodium, url("hop-sodium.jar"), null))));
        PackInstaller.Result hr = installer(tmp.resolve("hoppacks")).install(Mrpack.open(hop, LOCAL), Mrpack.Side.CLIENT,
                PackInstaller.Source.NONE, QUIET, new AtomicBoolean());
        MixinTestSupport.check("a redirect to an allowed host is followed", Files.exists(hr.dir().resolve("mods/sodium.jar")));
        Path redir = write(tmp, "redir.mrpack", entries(index("Redir", "1", FABRIC, file("mods/sodium.jar", sodium, url("redir-sodium.jar"), null))));
        try {
            installer(tmp.resolve("redirpacks")).install(Mrpack.open(redir, LOCAL), Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET,
                    new AtomicBoolean());
            MixinTestSupport.check("a redirect to a host off the allowlist is refused", false);
        } catch (java.io.IOException e) {
            MixinTestSupport.check("a redirect to a host off the allowlist is refused", e.getMessage().contains("redirect refused"));
        }
        MixinTestSupport.eq("refused redirect leaves nothing", List.of(), listAll(tmp.resolve("redirpacks")));

        AtomicBoolean cancel = new AtomicBoolean(true);
        try {
            installer(tmp.resolve("cancelpacks")).install(mp, Mrpack.Side.CLIENT, PackInstaller.Source.NONE, QUIET, cancel);
            MixinTestSupport.check("cancel stops the install", false);
        } catch (PackInstaller.Cancelled e) {
            MixinTestSupport.check("cancel stops the install", true);
        }
        MixinTestSupport.eq("cancel leaves nothing", List.of(), listAll(tmp.resolve("cancelpacks")));
        AtomicBoolean cancelMid = new AtomicBoolean();
        try {
            installer(tmp.resolve("cancel2")).install(mp, Mrpack.Side.CLIENT, PackInstaller.Source.NONE, (m, f) -> cancelMid.set(true),
                    cancelMid);
            MixinTestSupport.check("cancel from the progress callback stops the install", false);
        } catch (PackInstaller.Cancelled e) {
            MixinTestSupport.check("cancel from the progress callback stops the install", true);
        }
        MixinTestSupport.eq("mid cancel leaves nothing", List.of(), listAll(tmp.resolve("cancel2")));

        validation(tmp, sodium);
        System.out.println("mrpack tests done");
    }

    static void validation(Path tmp, byte[] sodium) throws Exception {
        String ok = file("mods/sodium.jar", sodium, url("sodium.jar"), null);
        String h512 = hex("SHA-512", sodium);
        String h1 = hex("SHA-1", sodium);
        String dl = "[\"" + url("sodium.jar") + "\"]";
        int n = 0;
        for (String bad : new String[]{"../x.jar", "mods/../../x.jar", "/mods/x.jar", "mods\\\\x.jar", "mods//x.jar", "C:/mods/x.jar",
                "other/x.jar", "mods", "mods/", "mods/./x.jar", "x.jar", "world/level.dat", "mods/x\\u0000.jar"}) {
            Path p = write(tmp, "bad" + (n++) + ".mrpack", entries(index("V", "1", FABRIC, fileRaw(bad, h512, h1, 5, dl, null))));
            rejects("path refused: " + bad, p, null);
        }
        for (String good : new String[]{"mods/a.jar", "resourcepacks/a.zip", "shaderpacks/a.zip", "config/sub/a.toml"}) {
            Path p = write(tmp, "good" + (n++) + ".mrpack", entries(index("V", "1", FABRIC, fileRaw(good, h512, h1, 5, dl, null))));
            MixinTestSupport.check("path accepted: " + good, Mrpack.open(p, LOCAL).files().size() == 1);
        }
        rejects("duplicate paths refused", write(tmp, "dup.mrpack", entries(index("V", "1", FABRIC, ok, ok))), "duplicate");
        rejects("duplicate paths differing in case refused", write(tmp, "dupc.mrpack", entries(index("V", "1", FABRIC, ok,
                fileRaw("mods/SODIUM.jar", h512, h1, 5, dl, null)))), "duplicate");
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            many.add(fileRaw("mods/m" + i + ".jar", h512, h1, 5, dl, null));
        }
        Path manyZip = write(tmp, "many.mrpack", entries(index("V", "1", FABRIC, many.toArray(new String[0]))));
        try {
            Mrpack.open(manyZip, LOCAL, new Mrpack.Limits(5, 1000, 100000, 100, 1000, 1 << 20));
            MixinTestSupport.check("file count limit enforced", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("file count limit enforced", e.getMessage().contains("limit"));
        }
        MixinTestSupport.check("file count at the limit passes", Mrpack.open(manyZip, LOCAL,
                new Mrpack.Limits(6, 1000, 100000, 100, 1000, 1 << 20)).files().size() == 6);
        rejects("short sha512 refused", write(tmp, "h1.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", "ab".repeat(20), h1, 5, dl, null)))), "sha512");
        rejects("non hex sha512 refused", write(tmp, "h2.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", "zz".repeat(64), h1, 5, dl, null)))), "sha512");
        rejects("bad sha1 length refused", write(tmp, "h3.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, "abcd", 5, dl, null)))), "sha1");
        rejects("negative size refused", write(tmp, "s1.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, -4, dl, null)))), "size");
        rejects("absurd size refused", write(tmp, "s2.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, 99999999999999L, dl, null)))), "size");
        rejects("fractional size refused", write(tmp, "s3.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, 1, dl, null).replace("\"fileSize\":1", "\"fileSize\":1.5")))), "whole");
        rejects("zero downloads refused", write(tmp, "d1.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, 5, "[]", null)))), "download");
        rejects("missing downloads refused", write(tmp, "d2.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, 5, "[]", null).replace("\"downloads\":[],", "")))), "downloads");
        rejects("bad env value refused", write(tmp, "e1.mrpack", entries(index("V", "1", FABRIC,
                fileRaw("mods/a.jar", h512, h1, 5, dl, "{\"client\":\"maybe\"}")))), "env");
        rejects("format version 2 refused", write(tmp, "f2.mrpack", entries(index("V", "1", FABRIC, ok)
                .replace("\"formatVersion\":1", "\"formatVersion\":2"))), "formatVersion");
        rejects("other game refused", write(tmp, "g.mrpack", entries(index("V", "1", FABRIC, ok).replace("\"minecraft\",\"v", "\"terraria\",\"v")
                .replace("\"game\":\"minecraft\"", "\"game\":\"terraria\""))), "minecraft");
        rejects("missing minecraft dependency refused", write(tmp, "nd.mrpack", entries(index("V", "1", "{\"fabric-loader\":\"0.1\"}", ok))),
                "minecraft");
        rejects("two loaders refused", write(tmp, "tl.mrpack", entries(index("V", "1",
                "{\"minecraft\":\"1.21\",\"fabric-loader\":\"0.1\",\"forge\":\"1\"}", ok))), "loader");
        rejects("missing index refused", write(tmp, "ni.mrpack", Map.of("other.txt", b("x"))), "modrinth.index.json");
        rejects("broken json refused", write(tmp, "bj.mrpack", entries("{not json")), "JSON");
        Path notZip = tmp.resolve("notzip.mrpack");
        Files.writeString(notZip, "plain text");
        rejects("non zip refused", notZip, null);
        try {
            Mrpack.open(write(tmp, "big.mrpack", entries(index("V", "1", FABRIC, ok))), LOCAL, new Mrpack.Limits(10, 1000, 10000, 10, 1000, 100));
            MixinTestSupport.check("index over the size limit refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("index over the size limit refused", e.getMessage().contains("too large"));
        }

        Path hostOk = write(tmp, "host.mrpack", entries(index("V", "1", FABRIC, ok)));
        try {
            Mrpack.open(hostOk, HostPolicy.MODRINTH);
            MixinTestSupport.check("local http host refused by the default policy", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("local http host refused by the default policy", e.getMessage().contains("https"));
        }
        try {
            Mrpack.open(hostOk, HostPolicy.of(false, "127.0.0.1"));
            MixinTestSupport.check("plain http refused unless allowed", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("plain http refused unless allowed", e.getMessage().contains("https"));
        }
        for (String good : new String[]{"https://cdn.modrinth.com/data/AANobbMI/versions/x/s.jar", "https://github.com/a/b/releases/download/1/x.jar",
                "https://raw.githubusercontent.com/a/b/main/x.jar", "https://gitlab.com/a/b/-/raw/main/x.jar", "https://CDN.Modrinth.com/x.jar"}) {
            Path p = write(tmp, "ok" + (n++) + ".mrpack", entries(index("V", "1", FABRIC, fileRaw("mods/a.jar", h512, h1, 5,
                    "[\"" + good + "\"]", null))));
            MixinTestSupport.check("allowed host accepted: " + good, Mrpack.open(p, HostPolicy.MODRINTH).files().size() == 1);
        }
        for (String bad : new String[]{"https://evil.example/x.jar", "https://cdn.modrinth.com.evil.example/x.jar", "https://notcdn.modrinth.com/x.jar",
                "https://user@cdn.modrinth.com/x.jar", "http://cdn.modrinth.com/x.jar", "ftp://cdn.modrinth.com/x.jar", "file:///etc/passwd",
                "https://objects.githubusercontent.com/x.jar", "cdn.modrinth.com/x.jar", "https://127.0.0.1/x.jar"}) {
            Path p = write(tmp, "nok" + (n++) + ".mrpack", entries(index("V", "1", FABRIC, fileRaw("mods/a.jar", h512, h1, 5,
                    "[\"" + bad + "\"]", null))));
            try {
                Mrpack.open(p, HostPolicy.MODRINTH);
                MixinTestSupport.check("host refused: " + bad, false);
            } catch (IllegalArgumentException e) {
                MixinTestSupport.check("host refused: " + bad, true);
            }
        }
        try {
            Mrpack.open(write(tmp, "mix.mrpack", entries(index("V", "1", FABRIC, fileRaw("mods/a.jar", h512, h1, 5,
                    "[\"https://cdn.modrinth.com/a.jar\",\"https://evil.example/a.jar\"]", null)))), HostPolicy.MODRINTH);
            MixinTestSupport.check("one bad url among several refuses the pack", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("one bad url among several refuses the pack", true);
        }

        for (String evil : new String[]{"overrides/../../escape.txt", "overrides/config/../../../escape.txt", "client-overrides/../escape.txt",
                "server-overrides/config/..\\\\escape.txt", "overrides//abs.txt", "overrides/C:/x.txt"}) {
            Path p = write(tmp, "zs" + (n++) + ".mrpack", entries(index("V", "1", FABRIC, ok), evil, b("pwn")));
            Path dest = tmp.resolve("zsdest" + n);
            try {
                Mrpack.open(p, LOCAL);
                MixinTestSupport.check("zip slip refused: " + evil, false);
            } catch (IllegalArgumentException e) {
                MixinTestSupport.check("zip slip refused: " + evil, !Files.exists(dest) && !Files.exists(tmp.resolve("escape.txt")));
            }
        }
        Path slip = write(tmp, "slipdirect.mrpack", entries(index("V", "1", FABRIC, ok), "overrides/config/../../escape2.txt", b("pwn")));
        try {
            new Mrpack(slip, "V", "1", "", Map.of("minecraft", "1.21"), List.of(), Mrpack.Limits.DEFAULT)
                    .extractOverrides(Mrpack.Side.CLIENT, tmp.resolve("slipdest"));
            MixinTestSupport.check("extraction itself refuses a slipped entry", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("extraction itself refuses a slipped entry", !Files.exists(tmp.resolve("escape2.txt")));
        }
        Path bomb = write(tmp, "bomb.mrpack", entries(index("V", "1", FABRIC, ok), "overrides/config/big.bin", new byte[5000]));
        try {
            Mrpack.open(bomb, LOCAL, new Mrpack.Limits(10, 1000, 10000, 10, 1000, 1 << 20)).extractOverrides(Mrpack.Side.CLIENT,
                    tmp.resolve("bombdest"));
            MixinTestSupport.check("override byte limit enforced", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("override byte limit enforced", !Files.exists(tmp.resolve("bombdest/config/big.bin")));
        }
        Path many2 = write(tmp, "manyov.mrpack", entries(index("V", "1", FABRIC, ok), "overrides/config/a", b("1"), "overrides/config/b", b("1"),
                "overrides/config/c", b("1")));
        try {
            Mrpack.open(many2, LOCAL, new Mrpack.Limits(10, 1000, 10000, 2, 1000, 1 << 20));
            MixinTestSupport.check("override entry limit enforced", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("override entry limit enforced", e.getMessage().contains("override"));
        }
    }
}
