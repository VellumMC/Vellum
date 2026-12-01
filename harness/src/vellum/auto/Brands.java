package vellum.auto;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;

public final class Brands {
    static final int MAX_SERVERS = 512;
    static final int MAX_BRAND = 64;

    private final Path file;
    private Properties known;

    public Brands(Path file) {
        this.file = file;
    }

    public synchronized String get(String address) {
        return address == null ? null : load().getProperty(key(address));
    }

    public synchronized void put(String address, String brand) {
        if (address == null || address.isBlank() || brand == null || brand.isBlank()) {
            return;
        }
        String key = key(address);
        String value = brand.length() > MAX_BRAND ? brand.substring(0, MAX_BRAND) : brand;
        Properties p = load();
        if (value.equals(p.getProperty(key))) {
            return;
        }
        if (!p.containsKey(key) && p.size() >= MAX_SERVERS) {
            p.remove(p.keys().nextElement());
        }
        p.setProperty(key, value);
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "brands", ".tmp");
            try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                p.store(out, null);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("  could not save " + file + ": " + e);
        }
    }

    private Properties load() {
        if (known == null) {
            known = new Properties();
            if (Files.isRegularFile(file)) {
                try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    known.load(in);
                } catch (IOException | IllegalArgumentException e) {
                    System.err.println("  could not read " + file + ": " + e);
                }
            }
        }
        return known;
    }

    static String key(String address) {
        return address.strip().toLowerCase(Locale.ROOT);
    }
}
