package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ThemeDetect {
    public interface Runner {
        String run(String... command);
    }

    private static final Pattern WINDOWS = Pattern.compile("AppsUseLightTheme\\s+REG_DWORD\\s+0x([0-9a-fA-F]+)");

    private ThemeDetect() {
    }

    public static Boolean parseMac(String output) {
        return output != null && output.toLowerCase(Locale.ROOT).contains("dark");
    }

    public static Boolean parseWindows(String output) {
        if (output == null) {
            return null;
        }
        Matcher m = WINDOWS.matcher(output);
        if (!m.find()) {
            return null;
        }
        return Long.parseLong(m.group(1), 16) == 0;
    }

    public static Boolean parseGnome(String output) {
        if (output == null) {
            return null;
        }
        String s = output.toLowerCase(Locale.ROOT);
        if (s.contains("prefer-dark")) {
            return true;
        }
        if (s.contains("prefer-light")) {
            return false;
        }
        return null;
    }

    public static Boolean parseKde(String output) {
        if (output == null || output.isBlank()) {
            return null;
        }
        return output.toLowerCase(Locale.ROOT).contains("dark");
    }

    public static Boolean detect(String osName, Runner runner) {
        String os = osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac") || os.contains("darwin")) {
            return parseMac(runner.run("defaults", "read", "-g", "AppleInterfaceStyle"));
        }
        if (os.contains("win")) {
            return parseWindows(runner.run("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v",
                    "AppsUseLightTheme"));
        }
        Boolean g = parseGnome(runner.run("gsettings", "get", "org.gnome.desktop.interface", "color-scheme"));
        if (g != null) {
            return g;
        }
        return parseKde(runner.run("kreadconfig6", "--group", "General", "--key", "ColorScheme"));
    }

    public static boolean dark(String mode, String osName, Runner runner) {
        String m = mode == null ? "auto" : mode.strip().toLowerCase(Locale.ROOT);
        if (m.equals("dark")) {
            return true;
        }
        if (m.equals("light")) {
            return false;
        }
        Boolean d = detect(osName, runner);
        return d == null || d;
    }

    public static String mode() {
        String p = System.getProperty("vellum.theme");
        return p == null || p.isBlank() ? "auto" : p;
    }

    public static Runner system() {
        return command -> {
            try {
                Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
                p.getOutputStream().close();
                byte[] out = p.getInputStream().readNBytes(4096);
                if (!p.waitFor(2, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    return null;
                }
                return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
            } catch (IOException e) {
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        };
    }
}
