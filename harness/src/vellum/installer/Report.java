package vellum.installer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Report {
    private final List<Path> written = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    void wrote(Path file, String what) {
        written.add(file);
        lines.add("Wrote " + what + ": " + file);
    }

    void skipped(String message) {
        lines.add("Skipped: " + message);
    }

    void note(String message) {
        lines.add(message);
    }

    void warn(String message) {
        warnings.add(message);
        lines.add("Warning: " + message);
    }

    void merge(Report o) {
        written.addAll(o.written);
        lines.addAll(o.lines);
        warnings.addAll(o.warnings);
    }

    public List<Path> written() {
        return written;
    }

    public List<String> lines() {
        return lines;
    }

    public List<String> warnings() {
        return warnings;
    }

    public String text() {
        return String.join("\n", lines);
    }
}
