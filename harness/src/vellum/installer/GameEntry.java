package vellum.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

// Linux desktops take a taskbar icon from the entry named after the window's app ID, and otherwise show the launcher's.
public final class GameEntry {
    public static final String ID = "net.vellum.game";

    private GameEntry() {
    }

    static Path dataHome(PrismLocator.Env env) {
        String x = env.vars().get("XDG_DATA_HOME");
        return x == null || x.isBlank() ? env.home().resolve(".local").resolve("share") : Path.of(x);
    }

    public static Path entryPath(PrismLocator.Env env) {
        return dataHome(env).resolve("applications").resolve(ID + ".desktop");
    }

    public static Path iconPath(PrismLocator.Env env) {
        return dataHome(env).resolve("vellum").resolve(ID + ".png");
    }

    static String text(Path icon) {
        return "[Desktop Entry]\nType=Application\nName=Minecraft (Vellum)\nExec=true\nIcon=" + icon
                + "\nNoDisplay=true\nTerminal=false\nStartupWMClass=" + ID + "\n";
    }

    static boolean applies(PrismLocator.Env env) {
        return env != null && env.osName().toLowerCase(Locale.ROOT).contains("linux");
    }

    public static void install(PrismLocator.Env env, Report report) {
        if (!applies(env)) {
            return;
        }
        try (InputStream in = GameEntry.class.getResourceAsStream("/logo.png")) {
            if (in != null) {
                install(env, report, in.readAllBytes());
            }
        } catch (IOException e) {
            report.warn("The taskbar icon entry could not be written: " + e.getMessage());
        }
    }

    public static void install(PrismLocator.Env env, Report report, byte[] png) throws IOException {
        if (!applies(env)) {
            return;
        }
        Path icon = iconPath(env).toAbsolutePath();
        write(icon, png, report, "game icon");
        write(entryPath(env), text(icon).getBytes(StandardCharsets.UTF_8), report, "taskbar icon entry");
    }

    private static void write(Path file, byte[] data, Report report, String what) throws IOException {
        if (Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), data)) {
            return;
        }
        Files.createDirectories(file.getParent());
        Fs.write(file, data);
        report.wrote(file, what);
    }

    public static void remove(PrismLocator.Env env, Report report) throws IOException {
        if (!applies(env)) {
            return;
        }
        Path entry = entryPath(env);
        Path icon = iconPath(env).toAbsolutePath();
        if (!Files.isRegularFile(entry) || !Files.readString(entry, StandardCharsets.UTF_8).equals(text(icon))) {
            return;
        }
        Files.delete(entry);
        Files.deleteIfExists(icon);
        report.note("Removed " + entry);
    }
}
