package vellum.installer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Report {
    private final List<Path> written = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private String summary = "";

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

    public void summary(String s) {
        summary = s;
    }

    public String summaryText() {
        if (!summary.isEmpty()) {
            return summary;
        }
        return (written.isEmpty() ? "" : "Wrote " + written.size() + (written.size() == 1 ? " file. " : " files. ")) + "Details are in the log.";
    }

    void merge(Report o) {
        if (!o.summary.isEmpty()) {
            summary = o.summary;
        }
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
