import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import vellum.auto.AutoConfig;
import vellum.auto.FileServer;
import vellum.auto.Installer;
import vellum.auto.Manifest;

public class AutoInstallTest {
    static void write(Path dir, String name, String content) throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name), content);
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("autoinstall");
        AutoConfig defaults = AutoConfig.defaults();
        MixinTestSupport.check("everything is off by default", !defaults.serverEnabled() && !defaults.clientEnabled() && !defaults.serverRequired());
        MixinTestSupport.eq("consent defaults to ask", "ask", defaults.clientConsent());
        AutoConfig missing = AutoConfig.load(tmp.resolve("nope.properties"));
        MixinTestSupport.check("a missing config file stays off", !missing.serverEnabled() && !missing.clientEnabled());
        write(tmp, "c.properties", "autoinstall.server.enabled=true\nautoinstall.server.port=31000\nautoinstall.client.consent=bogus\nautoinstall.client.max-total-mb=2\n");
        AutoConfig loaded = AutoConfig.load(tmp.resolve("c.properties"));
        MixinTestSupport.check("server flag and port read", loaded.serverEnabled() && loaded.serverPort() == 31000 && !loaded.clientEnabled());
        MixinTestSupport.eq("bad consent value falls back to ask", "ask", loaded.clientConsent());
        MixinTestSupport.eq("max total is in megabytes", 2L << 20, loaded.maxTotalBytes());

        for (String bad : new String[]{"../x.jar", "x.exe", "a/b.jar", "a b.jar", ".jar", "..jar.jar", "x.jar.txt", ""}) {
            MixinTestSupport.check("name refused: '" + bad + "'", !Manifest.validName(bad));
        }
        MixinTestSupport.check("plain jar name accepted", Manifest.validName("sodium-fabric-0.9.3+mc26.3.jar"));

        Path pack = tmp.resolve("pack");
        write(pack, "a.jar", "alpha-v1");
        write(pack, "b.jar", "bravo-v1");
        write(pack, "notes.txt", "ignored");
        write(pack, "bad name.jar", "ignored");
        Manifest m = Manifest.scan(pack, "demo");
        MixinTestSupport.eq("scan keeps only valid jars", List.of("a.jar", "b.jar"), m.entries().stream().map(Manifest.Entry::name).toList());
        MixinTestSupport.eq("manifest hash is stable", m.hash(), Manifest.scan(pack, "demo").hash());
        Manifest round = Manifest.parse(m.json(), defaults);
        MixinTestSupport.eq("manifest round trip", m.hash(), round.hash());
        String evil = "{\"name\":\"x\",\"entries\":[{\"name\":\"../evil.jar\",\"sha256\":\"" + "0".repeat(64) + "\",\"size\":1}]}";
        try {
            Manifest.parse(evil.getBytes(), defaults);
            MixinTestSupport.check("traversal entry refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("traversal entry refused", true);
        }
        String dup = "{\"name\":\"x\",\"entries\":[{\"name\":\"a.jar\",\"sha256\":\"" + "0".repeat(64) + "\",\"size\":1},{\"name\":\"a.jar\",\"sha256\":\""
                + "1".repeat(64) + "\",\"size\":1}]}";
        try {
            Manifest.parse(dup.getBytes(), defaults);
            MixinTestSupport.check("duplicate entry refused", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("duplicate entry refused", true);
        }
        AutoConfig tiny = new AutoConfig(false, 0, false, "", true, "always", 10, 400);
        try {
            Manifest.parse(m.json(), tiny);
            MixinTestSupport.check("size limit enforced", false);
        } catch (IllegalArgumentException e) {
            MixinTestSupport.check("size limit enforced", true);
        }

        try (FileServer server = new FileServer(pack, "demo")) {
            int port = server.start(0);
            AutoConfig on = new AutoConfig(false, 0, false, "", true, "always", defaults.maxTotalBytes(), defaults.maxFiles());
            Path profile = tmp.resolve("profile");
            Manifest got = Installer.fetchManifest("127.0.0.1", port, m.hash(), on);
            MixinTestSupport.eq("manifest fetched", m.hash(), got.hash());
            try {
                Installer.fetchManifest("127.0.0.1", port, "f".repeat(64), on);
                MixinTestSupport.check("wrong offered hash refused", false);
            } catch (java.io.IOException e) {
                MixinTestSupport.check("wrong offered hash refused", e.getMessage().contains("does not match"));
            }
            Installer.Plan plan = Installer.plan(got, profile);
            MixinTestSupport.eq("first plan downloads both", 2, plan.download().size());
            List<String> steps = new ArrayList<>();
            Installer.Result r = Installer.install("127.0.0.1", port, plan, profile, steps::add);
            MixinTestSupport.eq("two files installed", 2, r.downloaded());
            MixinTestSupport.eq("content arrived intact", "alpha-v1", Files.readString(profile.resolve("mods/a.jar")));
            MixinTestSupport.eq("installed manifest recorded", m.hash(), Installer.installedManifest(profile));
            MixinTestSupport.check("progress was reported", steps.size() == 2 && steps.get(0).startsWith("Downloading"));
            MixinTestSupport.check("second plan is up to date", Installer.plan(got, profile).upToDate());

            write(pack, "a.jar", "alpha-v2");
            Files.delete(pack.resolve("b.jar"));
            write(pack, "c.jar", "charlie");
            Manifest next = Installer.fetchManifest("127.0.0.1", port, Manifest.scan(pack, "demo").hash(), on);
            Installer.Plan p2 = Installer.plan(next, profile);
            MixinTestSupport.eq("update downloads the changed and new jars", List.of("a.jar", "c.jar"), p2.download().stream().map(Manifest.Entry::name).toList());
            MixinTestSupport.eq("update removes the dropped jar", List.of("b.jar"), p2.remove());
            Installer.install("127.0.0.1", port, p2, profile, s -> {
            });
            MixinTestSupport.eq("changed jar replaced", "alpha-v2", Files.readString(profile.resolve("mods/a.jar")));
            MixinTestSupport.check("dropped jar removed", !Files.exists(profile.resolve("mods/b.jar")));
            write(profile.resolve("mods"), "user-own.jar", "not ours");
            Installer.install("127.0.0.1", port, Installer.plan(next, profile), profile, s -> {
            });
            MixinTestSupport.check("files the user put there are never touched", Files.exists(profile.resolve("mods/user-own.jar")));

            Manifest.Entry real = next.entries().get(0);
            Manifest lie = new Manifest("demo", List.of(new Manifest.Entry(real.name(), real.sha256(), 3)));
            try {
                Installer.install("127.0.0.1", port, Installer.plan(lie, tmp.resolve("p3")), tmp.resolve("p3"), s -> {
                });
                MixinTestSupport.check("oversize download refused", false);
            } catch (java.io.IOException e) {
                MixinTestSupport.check("oversize download refused", e.getMessage().contains("too large"));
            }
            Manifest forged = new Manifest("demo", List.of(new Manifest.Entry("z.jar", "a".repeat(64), 5)));
            try {
                Installer.install("127.0.0.1", port, Installer.plan(forged, tmp.resolve("p4")), tmp.resolve("p4"), s -> {
                });
                MixinTestSupport.check("unknown hash refused", false);
            } catch (java.io.IOException e) {
                MixinTestSupport.check("unknown hash refused", e.getMessage().contains("404"));
            }
            MixinTestSupport.check("a failed install leaves no jar behind", !Files.exists(tmp.resolve("p4/mods/z.jar")));
        }
        System.exit(MixinTestSupport.finish());
    }
}
