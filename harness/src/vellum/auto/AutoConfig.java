package vellum.auto;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record AutoConfig(boolean serverEnabled, int serverPort, boolean serverRequired, String serverName, boolean clientEnabled,
                         String clientConsent, long maxTotalBytes, int maxFiles) {
    public static final long DEFAULT_MAX_TOTAL = 512L << 20;
    public static final int DEFAULT_MAX_FILES = 400;

    public static AutoConfig defaults() {
        return new AutoConfig(false, 25610, false, "", false, "ask", DEFAULT_MAX_TOTAL, DEFAULT_MAX_FILES);
    }

    public static AutoConfig load(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
            } catch (IOException e) {
                return defaults();
            }
        }
        AutoConfig d = defaults();
        String consent = p.getProperty("autoinstall.client.consent", d.clientConsent()).trim();
        if (!consent.equals("always") && !consent.equals("ask") && !consent.equals("never")) {
            consent = "ask";
        }
        return new AutoConfig(bool(p, "autoinstall.server.enabled"), integer(p, "autoinstall.server.port", d.serverPort()),
                bool(p, "autoinstall.server.required"), p.getProperty("autoinstall.server.name", "").trim(), bool(p, "autoinstall.client.enabled"),
                consent, integer(p, "autoinstall.client.max-total-mb", (int) (d.maxTotalBytes() >> 20)) * (1L << 20),
                integer(p, "autoinstall.client.max-files", d.maxFiles()));
    }

    /** A true or false option from the file, or the default when it is missing or not a boolean. */
    public static boolean flag(Path file, String key, boolean fallback) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
            } catch (IOException e) {
                return fallback;
            }
        }
        String v = p.getProperty(key, "").trim();
        return v.equalsIgnoreCase("true") || (!v.equalsIgnoreCase("false") && fallback);
    }

    /** Sets one key in the file, keeping every other line, comment and key as it was. */
    public static synchronized void set(Path file, String key, String value) throws IOException {
        java.util.List<String> lines = Files.isRegularFile(file) ? new java.util.ArrayList<>(Files.readAllLines(file)) : new java.util.ArrayList<>();
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).strip();
            if (!t.startsWith("#") && !t.startsWith("!") && (t.startsWith(key + "=") || t.startsWith(key + " =") || t.startsWith(key + ":"))) {
                lines.set(i, key + "=" + value);
                found = true;
            }
        }
        if (!found) {
            lines.add(key + "=" + value);
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Files.write(part, lines);
        Files.move(part, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    static boolean bool(Properties p, String key) {
        return Boolean.parseBoolean(p.getProperty(key, "false").trim());
    }

    static int integer(Properties p, String key, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(key, "").trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
