package vellum.installer.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class FolderModel {
    public static final String UP = "..";

    private Path current;
    private final List<String> entries = new ArrayList<>();
    private String error = "";

    public FolderModel(Path start) {
        open(start);
    }

    public static Path nearestFolder(String text) {
        Path p = null;
        try {
            p = text == null || text.isBlank() ? null : Path.of(text.strip()).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            p = null;
        }
        while (p != null && !Files.isDirectory(p)) {
            p = p.getParent();
        }
        return p != null ? p : Path.of(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
    }

    public Path current() {
        return current;
    }

    public List<String> entries() {
        return entries;
    }

    public String error() {
        return error;
    }

    public boolean hasUp() {
        return current.getParent() != null;
    }

    public boolean open(Path dir) {
        Path d = dir.toAbsolutePath().normalize();
        List<String> found = new ArrayList<>();
        try (Stream<Path> s = Files.list(d)) {
            s.filter(Files::isDirectory).filter(p -> {
                try {
                    return !Files.isHidden(p) && !p.getFileName().toString().startsWith(".");
                } catch (IOException e) {
                    return false;
                }
            }).map(p -> p.getFileName().toString()).forEach(found::add);
        } catch (IOException | RuntimeException e) {
            error = "Cannot read this folder";
            return false;
        }
        found.sort((a, b) -> a.toLowerCase(Locale.ROOT).compareTo(b.toLowerCase(Locale.ROOT)));
        error = "";
        current = d;
        entries.clear();
        if (hasUp()) {
            entries.add(UP);
        }
        entries.addAll(found);
        return true;
    }

    public boolean enter(int index) {
        if (index < 0 || index >= entries.size()) {
            return false;
        }
        String e = entries.get(index);
        if (e.equals(UP) && hasUp()) {
            return open(current.getParent());
        }
        return open(current.resolve(e));
    }

    public boolean up() {
        return hasUp() && open(current.getParent());
    }
}
