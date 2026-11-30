package vellum.launch;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class ClientMain {
    private ClientMain() {
    }

    public static void main(String[] args) throws Exception {
        Path cwd = Path.of("").toAbsolutePath();
        GameClasspath.Found found = GameClasspath.find(System.getProperty("java.class.path"), cwd);
        Path gameDir = LaunchArgs.gameDir(args, cwd);
        Files.createDirectories(gameDir);
        System.setProperty("vellum.session", System.getProperty("vellum.session", "true"));
        if (System.getProperty("vellum.mods") == null) {
            System.setProperty("vellum.mods", gameDir.resolve("mods").toString());
        }
        String[] later = LaunchArgs.withoutQuickPlay(args);
        Isolate.run(ClientMain.class, "ClientLoop", "run", new Class<?>[]{int.class, Path.class, List.class, Path.class, String[].class,
                String[].class}, 1, found.gameJar(), found.libraries(), gameDir, args, later);
    }
}
