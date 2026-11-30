import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import vellum.launch.GameClasspath;
import vellum.launch.LaunchArgs;
import vellum.launch.ServerLayout;

public class LaunchArgsTest {
    static int pass;
    static int fail;

    static void check(String name, boolean ok) {
        if (ok) {
            pass++;
            System.out.println("PASS " + name);
        } else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    static Path zip(Path p, String... entries) throws IOException {
        Files.createDirectories(p.getParent());
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(p))) {
            for (int i = 0; i + 1 < entries.length; i += 2) {
                z.putNextEntry(new ZipEntry(entries[i]));
                z.write(entries[i + 1].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return p;
    }

    public static void main(String[] a) throws Exception {
        Path t = Files.createTempDirectory(Path.of(".dev").toAbsolutePath(), "launch");
        String sep = java.io.File.pathSeparator;
        Path game = zip(t.resolve("versions/26.3/26.3.jar"), "net/minecraft/client/main/Main.class", "x");
        Path lib1 = zip(t.resolve("libraries/a/a.jar"), "a.txt", "a");
        Path lib2 = zip(t.resolve("libraries/b/b.jar"), "b.txt", "b");
        Path own = zip(t.resolve("vellum-client.jar"), "vellum/launch/ClientMain.class", "x");
        String cp = lib1 + sep + game + sep + own + sep + lib2 + sep + t.resolve("classes") + sep + lib1;
        GameClasspath.Found f = GameClasspath.find(cp, t);
        check("game jar found", f.gameJar().equals(game.toAbsolutePath().normalize()));
        check("libraries exclude game, own jar, directories and duplicates",
                f.libraries().equals(List.of(lib1.toAbsolutePath().normalize(), lib2.toAbsolutePath().normalize())));
        Path alt = zip(t.resolve("alt/client.jar"), "net/minecraft/client/Minecraft.class", "x");
        check("fallback marker", GameClasspath.find(lib1 + sep + alt, t).gameJar().equals(alt.toAbsolutePath().normalize()));
        boolean threw = false;
        try {
            GameClasspath.find(lib1 + sep + lib2, t);
        } catch (IllegalStateException e) {
            threw = e.getMessage().contains("no Minecraft client jar");
        }
        check("missing game jar is reported", threw);
        check("relative entries resolve against base",
                GameClasspath.find("versions/26.3/26.3.jar" + sep + "libraries/a/a.jar", t).libraries()
                        .equals(List.of(lib1.toAbsolutePath().normalize())));
        check("null and blank class path", GameClasspath.entries(null, t).isEmpty() && GameClasspath.entries(sep + sep, t).isEmpty());

        String[] args = {"--username", "Steve", "--gameDir", "/tmp/inst/.minecraft", "--version", "26.3", "--quickPlayPath", "q.json",
                "--quickPlayMultiplayer", "host:1", "--width", "854"};
        check("value", "Steve".equals(LaunchArgs.value(args, "--username")) && LaunchArgs.value(args, "--nope") == null);
        check("value with equals", "x".equals(LaunchArgs.value(new String[]{"--gameDir=x"}, "--gameDir")));
        check("gameDir absolute", LaunchArgs.gameDir(args, t).equals(Path.of("/tmp/inst/.minecraft")));
        check("gameDir relative", LaunchArgs.gameDir(new String[]{"--gameDir", "run"}, t).equals(t.toAbsolutePath().resolve("run").normalize()));
        check("gameDir default is cwd", LaunchArgs.gameDir(new String[]{"--version", "1"}, t).equals(t.toAbsolutePath().normalize()));
        check("trailing option without value", LaunchArgs.value(new String[]{"--gameDir"}, "--gameDir") == null);
        check("quick play stripped", List.of(LaunchArgs.withoutQuickPlay(args)).equals(
                List.of("--username", "Steve", "--gameDir", "/tmp/inst/.minecraft", "--version", "26.3", "--width", "854")));
        check("quick play equals form stripped", List.of(LaunchArgs.withoutQuickPlay(
                new String[]{"--quickPlayRealms=7", "--demo", "--quickPlaySingleplayer", "--width", "1"})).equals(
                List.of("--demo", "--width", "1")));

        Path srv = t.resolve("srv");
        Files.createDirectories(srv);
        zip(srv.resolve("server.jar"), "META-INF/versions.list", "abc123def456\t26.3\t26.3/server-26.3.jar\n",
                "META-INF/versions/26.3/server-26.3.jar", "g", "META-INF/libraries/x/y/1/y-1.jar", "l1",
                "META-INF/libraries/a/b/1/b-1.jar", "l2", "META-INF/../evil.txt", "no");
        LaunchArgs.ServerArgs sa = LaunchArgs.server(new String[]{"--nogui", "--port", "1"}, null, srv);
        check("default server.jar", sa.serverJar().equals(srv.toAbsolutePath().resolve("server.jar")) && sa.gameArgs().length == 3);
        Path other = zip(srv.resolve("other/custom.jar"), "META-INF/versions.list", "h\ti\tp\n");
        sa = LaunchArgs.server(new String[]{"other/custom.jar", "nogui"}, null, srv);
        check("jar as first argument", sa.serverJar().equals(other.toAbsolutePath()) && List.of(sa.gameArgs()).equals(List.of("nogui")));
        sa = LaunchArgs.server(new String[]{"nogui"}, "other/custom.jar", srv);
        check("property wins", sa.serverJar().equals(other.toAbsolutePath()) && sa.gameArgs().length == 1);
        boolean missing = false;
        try {
            LaunchArgs.server(new String[0], "nothere.jar", srv);
        } catch (IOException e) {
            missing = e.getMessage().contains("does not exist");
        }
        check("missing explicit jar", missing);

        Path bare = t.resolve("bare");
        Files.createDirectories(bare);
        boolean none = false;
        try {
            LaunchArgs.server(new String[0], null, bare);
        } catch (IOException e) {
            none = e.getMessage().contains("no server.jar");
        }
        check("no server jar reported", none);
        zip(bare.resolve("minecraft_server.26.3.jar"), "META-INF/versions.list", "h\ti\tp\n");
        zip(bare.resolve("vellum-server.jar"), "META-INF/versions.list", "h\ti\tp\n", "vellum/launch/ClientMain.class", "x");
        check("single bundler jar is picked and own jar ignored",
                LaunchArgs.server(new String[0], null, bare).serverJar().getFileName().toString().equals("minecraft_server.26.3.jar"));
        zip(bare.resolve("second.jar"), "META-INF/versions.list", "h\ti\tp\n");
        boolean many = false;
        try {
            LaunchArgs.server(new String[0], null, bare);
        } catch (IOException e) {
            many = e.getMessage().contains("more than one");
        }
        check("ambiguous server jars reported", many);

        List<ServerLayout.Entry> es = ServerLayout.parseList("h1\tid1\tp/one.jar\n\nbad line\nh2\tid2\tp/two.jar\r\n");
        check("parseList", es.size() == 2 && es.get(1).path().equals("p/two.jar") && es.get(0).hash().equals("h1"));
        check("isBundler", ServerLayout.isBundler(srv.resolve("server.jar")) && !ServerLayout.isBundler(lib1));
        check("cacheKey from hash", ServerLayout.cacheKey(srv.resolve("server.jar")).equals("abc123def456"));
        Path cache = t.resolve("cache");
        ServerLayout.Layout lay = ServerLayout.extract(srv.resolve("server.jar"), cache);
        check("extracted game jar", lay.gameJar().equals(cache.toAbsolutePath().resolve("abc123def456/META-INF/versions/26.3/server-26.3.jar"))
                && Files.readString(lay.gameJar()).equals("g"));
        check("extracted libraries sorted", lay.libraries().size() == 2 && lay.libraries().get(0).toString().endsWith("a/b/1/b-1.jar"));
        check("no entry escaped", !Files.exists(cache.resolve("abc123def456/evil.txt")) && !Files.exists(cache.resolve("evil.txt")));
        Files.writeString(lay.gameJar(), "changed");
        ServerLayout.extract(srv.resolve("server.jar"), cache);
        check("second extract reuses the cache", Files.readString(lay.gameJar()).equals("changed"));

        System.out.println("launch: " + pass + " pass, " + fail + " fail");
        if (fail > 0) {
            System.exit(1);
        }
    }
}
