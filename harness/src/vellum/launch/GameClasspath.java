package vellum.launch;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

public final class GameClasspath {
    public record Found(Path gameJar, List<Path> libraries) {
    }

    public static final List<String> CLIENT_MARKERS = List.of("net/minecraft/client/main/Main.class",
            "net/minecraft/client/Minecraft.class");
    public static final String OWN_MARKER = "vellum/launch/ClientMain.class";

    private GameClasspath() {
    }

    public static List<Path> entries(String classpath, Path base) {
        List<Path> out = new ArrayList<>();
        if (classpath == null) {
            return out;
        }
        for (String s : classpath.split(File.pathSeparator)) {
            if (!s.isBlank()) {
                out.add(base.resolve(s.strip()).toAbsolutePath().normalize());
            }
        }
        return out;
    }

    public static boolean contains(Path jar, List<String> markers) {
        if (!Files.isRegularFile(jar)) {
            return false;
        }
        try (ZipFile z = new ZipFile(jar.toFile())) {
            for (String m : markers) {
                if (z.getEntry(m) != null) {
                    return true;
                }
            }
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static Found find(String classpath, Path base) {
        List<Path> all = entries(classpath, base);
        Path game = null;
        for (Path p : all) {
            if (contains(p, CLIENT_MARKERS)) {
                game = p;
                break;
            }
        }
        if (game == null) {
            throw new IllegalStateException("no Minecraft client jar on the class path (looked for "
                    + CLIENT_MARKERS.get(0) + " in " + all.size() + " entries)");
        }
        List<Path> libs = new ArrayList<>();
        for (Path p : all) {
            if (!p.equals(game) && Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar")
                    && !libs.contains(p) && !contains(p, List.of(OWN_MARKER))) {
                libs.add(p);
            }
        }
        return new Found(game, libs);
    }
}
