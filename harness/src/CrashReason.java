import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Says in a few lines why a generation did not come up: the exception that stopped loading, or the newest crash report. */
final class CrashReason {
    private CrashReason() {
    }

    static String of(Path gameDir, long sinceMillis, Throwable boot) {
        if (boot != null) {
            return describe(boot);
        }
        String report = fromReport(gameDir.resolve("crash-reports"), sinceMillis);
        return report != null ? report : "The game stopped before it reached the main menu.";
    }

    static String describe(Throwable t) {
        List<String> lines = new ArrayList<>();
        for (Throwable c = t; c != null && lines.size() < 6; c = c.getCause() == c ? null : c.getCause()) {
            lines.add((lines.isEmpty() ? "" : "Caused by: ") + c);
        }
        return String.join("\n", lines);
    }

    static String fromReport(Path dir, long sinceMillis) {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> s = Files.list(dir)) {
            Path newest = s.filter(p -> p.toString().endsWith(".txt") && p.toFile().lastModified() >= sinceMillis)
                    .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
            return newest == null ? null : parse(Files.readAllLines(newest));
        } catch (IOException e) {
            return null;
        }
    }

    static String parse(List<String> report) {
        List<String> out = new ArrayList<>();
        boolean in = false;
        for (String line : report) {
            if (!in) {
                if (line.startsWith("Description:")) {
                    out.add(line.substring("Description:".length()).trim());
                    in = true;
                }
                continue;
            }
            if (line.startsWith("-- ") || line.startsWith("A detailed walkthrough") || out.size() >= 9) {
                break;
            }
            if (line.isBlank() || line.startsWith("\tat ") || line.startsWith("\t... ")) {
                continue;
            }
            out.add(line);
        }
        return out.isEmpty() ? null : String.join("\n", out);
    }
}
