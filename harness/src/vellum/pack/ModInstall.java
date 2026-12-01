package vellum.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** Installs a Modrinth mod, and the mods it requires, into a mods folder. */
public final class ModInstall {
    private ModInstall() {
    }

    public record Done(List<String> files, List<String> skipped) {
    }

    /** Picks the newest release for the loader and game version, or the newest of any kind. */
    static Modrinth.Version choose(List<Modrinth.Version> versions) {
        for (Modrinth.Version v : versions) {
            if ("release".equals(v.versionType())) {
                return v;
            }
        }
        return versions.isEmpty() ? null : versions.get(0);
    }

    /**
     * Downloads the project into dest. have says whether a mod id or slug is already present, so required mods that are
     * there are not fetched again.
     */
    public static Done install(Modrinth api, String project, String minecraft, Path dest, Predicate<String> have, PackInstaller.Progress progress,
            AtomicBoolean cancel) throws IOException {
        return install(api, HostPolicy.MODRINTH, project, minecraft, dest, have, progress, cancel);
    }

    public static Done install(Modrinth api, HostPolicy hosts, String project, String minecraft, Path dest, Predicate<String> have,
            PackInstaller.Progress progress, AtomicBoolean cancel) throws IOException {
        List<String> files = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        fetch(api, hosts, project, minecraft, dest, have, progress, cancel, files, skipped, 0);
        return new Done(files, skipped);
    }

    static void fetch(Modrinth api, HostPolicy hosts, String project, String minecraft, Path dest, Predicate<String> have, PackInstaller.Progress progress,
            AtomicBoolean cancel, List<String> files, List<String> skipped, int depth) throws IOException {
        if (depth > 4) {
            skipped.add(project + " (too many nested requirements)");
            return;
        }
        Modrinth.Version v = choose(api.versions(project, "fabric", minecraft));
        if (v == null) {
            throw new IOException("No Fabric version of this mod for Minecraft " + minecraft + " on Modrinth.");
        }
        Modrinth.VersionFile f = v.primaryFile();
        if (!f.filename().endsWith(".jar") || !vellum.auto.Manifest.validName(f.filename())) {
            throw new IOException("The file " + f.filename() + " is not a mod jar.");
        }
        progress.update("Downloading " + f.filename(), 0.2);
        api.downloadPack(f, dest.resolve(f.filename()), hosts, cancel);
        files.add(f.filename());
        List<String> needed = api.requiredProjects(v.id());
        for (int i = 0; i < needed.size(); i++) {
            String[] d = api.describe(needed.get(i));
            if (have.test(d[0]) || files.contains(d[0])) {
                continue;
            }
            progress.update("Required: " + d[1], 0.5 + 0.4 * i / needed.size());
            have = have.or(d[0]::equals);
            try {
                fetch(api, hosts, needed.get(i), minecraft, dest, have, progress, cancel, files, skipped, depth + 1);
            } catch (IOException e) {
                if (e instanceof PackInstaller.Cancelled) {
                    throw e;
                }
                skipped.add(d[1] + ": " + e.getMessage());
            }
        }
    }

    /** True when a jar by this name is already in the folder. */
    public static boolean present(Path dest, String filename) {
        return Files.isRegularFile(dest.resolve(filename));
    }
}
