import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class RevertTest {
    static final List<String> REPORT = List.of("---- Minecraft Crash Report ----", "", "Time: 2026-12-01", "Description: Initializing game", "",
            "java.lang.LinkageError: required mixin failed for net.minecraft.client.gui.Gui", "\tat a.b.C.d(C.java:1)",
            "Caused by: MixinError: required 1 injection(s) but made 0", "\t... 5 more", "", "A detailed walkthrough of the error", "ignored");

    public static void main(String[] args) {
        MixinTestSupport.run("a crash report gives its description and exceptions", () -> {
            MixinTestSupport.eq("text", "Initializing game\njava.lang.LinkageError: required mixin failed for net.minecraft.client.gui.Gui\n"
                    + "Caused by: MixinError: required 1 injection(s) but made 0", CrashReason.parse(REPORT));
            return null;
        });
        MixinTestSupport.run("a loading exception lists its causes", () -> {
            Throwable t = new IllegalStateException("outer", new RuntimeException("inner"));
            MixinTestSupport.eq("text", "java.lang.IllegalStateException: outer\nCaused by: java.lang.RuntimeException: inner", CrashReason.describe(t));
            return null;
        });
        MixinTestSupport.run("the newest report since the start is used", () -> {
            Path game = Files.createTempDirectory("revert-game");
            Path reports = Files.createDirectories(game.resolve("crash-reports"));
            Files.write(reports.resolve("old.txt"), List.of("Description: old"));
            Files.setLastModifiedTime(reports.resolve("old.txt"), java.nio.file.attribute.FileTime.fromMillis(1000));
            MixinTestSupport.eq("none since", "The game stopped before it reached the main menu.", CrashReason.of(game, 5000, null));
            Files.write(reports.resolve("new.txt"), REPORT);
            MixinTestSupport.check("the new one", CrashReason.of(game, 5000, null).startsWith("Initializing game"));
            return null;
        });
        MixinTestSupport.run("the last working mods are kept as links and compared", () -> {
            Path root = Files.createTempDirectory("revert-mods");
            Path mods = Files.createDirectories(root.resolve("mods"));
            Path a = Files.writeString(mods.resolve("a.jar"), "aaa");
            Path b = Files.writeString(mods.resolve("b.jar"), "bbb");
            MixinTestSupport.check("nothing kept yet", !GoodMods.available(root));
            GoodMods.attempt = List.of(a, b);
            GoodMods.commit(root);
            MixinTestSupport.check("kept", GoodMods.available(root));
            MixinTestSupport.eq("the links hold the files", List.of("000-a.jar", "001-b.jar"),
                    Files.list(GoodMods.dir(root)).map(p -> p.getFileName().toString()).sorted().toList());
            Files.writeString(b, "changed!");
            Path c = Files.writeString(mods.resolve("c.jar"), "ccc");
            MixinTestSupport.eq("what differs", "added c.jar; changed b.jar", GoodMods.changes(List.of(a, b, c)));
            MixinTestSupport.eq("removed", "removed b.jar", GoodMods.changes(List.of(a)));
            MixinTestSupport.eq("the first jar is unchanged", "", GoodMods.changes(List.of(a, b)).contains("a.jar") ? "x" : "");
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
