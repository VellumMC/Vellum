package vellum.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import vellum.auto.Manifest;
import vellum.auto.Packs;

/** Makes and edits packs the player puts together: a folder under .vellum/packs with a mods folder. */
public final class PackBuilder {
    private PackBuilder() {
    }

    public static Path create(Path root, String name) throws IOException {
        String clean = name.strip();
        if (clean.isEmpty() || clean.length() > 64 || clean.chars().anyMatch(Character::isISOControl)) {
            throw new IOException("A pack needs a name of up to 64 characters.");
        }
        String seed = clean + "\n" + System.nanoTime();
        String id;
        try {
            id = Packs.idOf(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8))));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        Path dir = root.resolve(id);
        Files.createDirectories(dir.resolve("mods"));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", clean);
        meta.put("source", "custom");
        meta.put("files", new ArrayList<String>());
        Packs.write(dir, meta);
        return dir;
    }

    public static List<Path> jars(Path pack) throws IOException {
        Path mods = pack.resolve("mods");
        if (!Files.isDirectory(mods)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(mods)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList();
        }
    }

    /** Puts a jar in the pack's mods folder, as a link when the folders share a disk. */
    public static void add(Path pack, Path jar) throws IOException {
        String name = jar.getFileName().toString();
        if (!name.endsWith(".jar") || !Manifest.validName(name)) {
            throw new IOException(name + " is not a mod file Vellum can add to a pack.");
        }
        Path to = pack.resolve("mods").resolve(name);
        Files.createDirectories(to.getParent());
        Path part = to.resolveSibling(name + ".part");
        Files.deleteIfExists(part);
        try {
            Files.createLink(part, jar);
        } catch (IOException | UnsupportedOperationException e) {
            Files.copy(jar, part, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(part, to, StandardCopyOption.REPLACE_EXISTING);
        record(pack, "mods/" + name, true);
    }

    public static void remove(Path pack, String name) throws IOException {
        if (!Manifest.validName(name)) {
            throw new IOException("bad file name " + name);
        }
        Files.deleteIfExists(pack.resolve("mods").resolve(name));
        record(pack, "mods/" + name, false);
    }

    public static void delete(Path pack) {
        PackInstaller.deleteTree(pack);
    }

    @SuppressWarnings("unchecked")
    static void record(Path pack, String rel, boolean present) {
        Map<String, Object> meta = new LinkedHashMap<>(Packs.meta(pack));
        Set<String> files = new LinkedHashSet<>();
        if (meta.get("files") instanceof List<?> l) {
            for (Object o : l) {
                files.add(String.valueOf(o));
            }
        }
        if (present) {
            files.add(rel);
        } else {
            files.remove(rel);
        }
        meta.put("files", new ArrayList<>(files));
        Packs.write(pack, meta);
    }
}
