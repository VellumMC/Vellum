import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** The jars of the last generation that reached the main menu, kept as links so a failed reload can go back to them. */
final class GoodMods {
    private GoodMods() {
    }

    /** The jars the generation being loaded reads. */
    static volatile List<Path> attempt = List.of();

    private static Map<Path, String> good = Map.of();

    static Path dir(Path gameDir) {
        return gameDir.resolve(".vellum/lastgood");
    }

    static synchronized boolean available(Path gameDir) {
        return !good.isEmpty() && Files.isDirectory(dir(gameDir));
    }

    /** Links every jar of the generation that just came up, replacing the previous snapshot. */
    static synchronized void commit(Path gameDir) throws IOException {
        Path dir = dir(gameDir);
        Files.createDirectories(dir);
        try (Stream<Path> old = Files.list(dir)) {
            for (Path p : old.toList()) {
                Files.delete(p);
            }
        }
        Map<Path, String> now = new LinkedHashMap<>();
        int n = 0;
        for (Path jar : attempt) {
            Path to = dir.resolve(String.format("%03d-%s", n++, jar.getFileName()));
            try {
                Files.createLink(to, jar);
            } catch (IOException | UnsupportedOperationException e) {
                Files.copy(jar, to);
            }
            now.put(jar.toAbsolutePath().normalize(), signature(jar));
        }
        good = now;
    }

    static String signature(Path jar) {
        return jar.toFile().length() + ":" + jar.toFile().lastModified();
    }

    /** Names the jars that differ from the last working set, or an empty string when none do. */
    static synchronized String changes(List<Path> current) {
        List<String> added = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        Map<Path, String> left = new LinkedHashMap<>(good);
        for (Path jar : current) {
            String was = left.remove(jar.toAbsolutePath().normalize());
            if (was == null) {
                added.add(jar.getFileName().toString());
            } else if (!was.equals(signature(jar))) {
                changed.add(jar.getFileName().toString());
            }
        }
        List<String> removed = left.keySet().stream().map(p -> p.getFileName().toString()).toList();
        List<String> parts = new ArrayList<>();
        if (!added.isEmpty()) {
            parts.add("added " + String.join(", ", added));
        }
        if (!changed.isEmpty()) {
            parts.add("changed " + String.join(", ", changed));
        }
        if (!removed.isEmpty()) {
            parts.add("removed " + String.join(", ", removed));
        }
        return String.join("; ", parts);
    }
}
