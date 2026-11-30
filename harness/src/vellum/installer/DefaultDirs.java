package vellum.installer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public final class DefaultDirs {
    private DefaultDirs() {
    }

    public static Path minecraft() {
        return minecraft(System.getProperty("os.name", ""), System.getProperty("user.home", "."), System.getenv("APPDATA"));
    }

    public static Path minecraft(String osName, String home, String appData) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            Path base = appData == null || appData.isBlank() ? Path.of(home, "AppData", "Roaming") : Path.of(appData);
            return base.resolve(".minecraft");
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return Path.of(home, "Library", "Application Support", "minecraft");
        }
        Path flatpak = Path.of(home, ".var", "app", "com.mojang.Minecraft", ".minecraft");
        return Files.isDirectory(flatpak) ? flatpak : Path.of(home, ".minecraft");
    }
}
