package vellum.launch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class LaunchArgs {
    static final List<String> QUICK_PLAY = List.of("--quickPlayPath", "--quickPlaySingleplayer",
            "--quickPlayMultiplayer", "--quickPlayRealms");

    private LaunchArgs() {
    }

    public static String value(String[] args, String option) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals(option)) {
                return i + 1 < args.length ? args[i + 1] : null;
            }
            if (args[i].startsWith(option + "=")) {
                return args[i].substring(option.length() + 1);
            }
        }
        return null;
    }

    public static Path gameDir(String[] args, Path cwd) {
        String v = value(args, "--gameDir");
        Path base = cwd.toAbsolutePath();
        return v == null || v.isBlank() ? base.normalize() : base.resolve(v).normalize();
    }

    public static String[] withoutQuickPlay(String[] args) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            boolean eq = false;
            for (String q : QUICK_PLAY) {
                if (a.startsWith(q + "=")) {
                    eq = true;
                }
            }
            if (eq) {
                continue;
            }
            if (QUICK_PLAY.contains(a)) {
                if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                    i++;
                }
                continue;
            }
            out.add(a);
        }
        return out.toArray(String[]::new);
    }

    public record ServerArgs(Path serverJar, String[] gameArgs) {
    }

    public static ServerArgs server(String[] args, String property, Path cwd) throws IOException {
        String[] rest = args;
        String given = property == null || property.isBlank() ? null : property;
        if (given == null && args.length > 0 && args[0].endsWith(".jar")) {
            given = args[0];
            rest = java.util.Arrays.copyOfRange(args, 1, args.length);
        }
        Path base = cwd.toAbsolutePath();
        if (given != null) {
            Path p = base.resolve(given).normalize();
            if (!Files.isRegularFile(p)) {
                throw new IOException("the server jar " + p + " does not exist");
            }
            return new ServerArgs(p, rest);
        }
        Path def = base.resolve("server.jar");
        if (Files.isRegularFile(def)) {
            return new ServerArgs(def, rest);
        }
        List<Path> found = new ArrayList<>();
        try (Stream<Path> s = Files.list(base)) {
            for (Path p : s.filter(x -> x.getFileName().toString().endsWith(".jar")).sorted().toList()) {
                if (ServerLayout.isBundler(p) && !GameClasspath.contains(p, List.of(GameClasspath.OWN_MARKER))) {
                    found.add(p);
                }
            }
        }
        if (found.size() == 1) {
            return new ServerArgs(found.get(0), rest);
        }
        throw new IOException(found.isEmpty()
                ? "no server.jar in " + base + ", put the official server jar there or set -Dvellum.server.jar=<path>"
                : "more than one server jar in " + base + " (" + found + "), set -Dvellum.server.jar=<path>");
    }
}
