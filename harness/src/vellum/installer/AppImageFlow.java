package vellum.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public final class AppImageFlow {
    public static final String FOLDER = "PrismLauncher-Vellum";
    public static final String RECORD = "vellum-appimage.json";
    public static final String SCRIPT = "Prism-Vellum.sh";
    public static final String DESKTOP = "prism-vellum.desktop";
    public static final String DEFAULT_ICON = "org.prismlauncher.PrismLauncher";
    public static final String DEFAULT_CATEGORIES = "Game;ActionGame;AdventureGame;Simulation;";
    public static final long EXTRACT_TIMEOUT = 600_000;
    private static final Map<String, String> SHA_CACHE = new HashMap<>();

    private AppImageFlow() {
    }

    public static Path folderOf(Path appImage) {
        return appImage.toAbsolutePath().getParent().resolve(FOLDER);
    }

    public static Path extractedRoot(Path appImage) {
        Map<String, Object> r = readRecord(appImage);
        if (r != null && r.get("extractedRoot") instanceof String s && !s.isBlank()) {
            return Path.of(s).toAbsolutePath().normalize();
        }
        return folderOf(appImage).resolve("squashfs-root").toAbsolutePath().normalize();
    }

    public static boolean runsFrom(PrismProcs.Proc p, Path root) {
        String prefix = root.toString().endsWith("/") ? root.toString() : root + "/";
        if (p.exe() != null && p.exe().toAbsolutePath().normalize().startsWith(root)) {
            return true;
        }
        for (String a : p.args()) {
            if (a.startsWith(prefix) || a.equals(root.toString())) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAppImage(Path f) {
        try (InputStream in = Files.newInputStream(f)) {
            byte[] h = in.readNBytes(11);
            return h.length == 11 && h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F' && h[8] == 'A' && h[9] == 'I' && h[10] == 2;
        } catch (IOException e) {
            return false;
        }
    }

    public static synchronized String sha256(Path f) throws IOException {
        String key = f.toAbsolutePath() + "|" + Files.size(f) + "|" + Files.getLastModifiedTime(f).toMillis();
        String c = SHA_CACHE.get(key);
        if (c == null) {
            c = Fs.hex("SHA-256", f);
            SHA_CACHE.put(key, c);
        }
        return c;
    }

    static Map<String, Object> readRecord(Path app) {
        Path rec = folderOf(app).resolve(RECORD);
        if (!Files.isRegularFile(rec)) {
            return null;
        }
        try {
            return Js.parseObject(Files.readString(rec, StandardCharsets.UTF_8), rec.toString());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static PrismPatcher.Status status(Path app) {
        Map<String, Object> r = readRecord(app);
        if (r == null) {
            return new PrismPatcher.Status(PrismPatcher.State.UNPATCHED, "Not patched", List.of());
        }
        try {
            boolean replaced = Boolean.TRUE.equals(r.get("replaced"));
            Path source = replaced ? backupOf(app) : app;
            String recorded = Js.str(r, "appImageSha256", true, "record");
            if (!Files.isRegularFile(source)) {
                return new PrismPatcher.Status(PrismPatcher.State.UNPATCHED, "Not patched", List.of());
            }
            if (!sha256(source).equals(recorded)) {
                return new PrismPatcher.Status(PrismPatcher.State.PARTIAL, "Prism was updated since the last patch", List.of());
            }
            Path bin = Path.of(Js.str(r, "program", true, "record"));
            if (Files.isRegularFile(bin)) {
                PrismPatcher.State ps = PrismPatcher.status(bin).state();
                if (ps == PrismPatcher.State.PATCHED) {
                    return new PrismPatcher.Status(PrismPatcher.State.PATCHED, "Patched", List.of());
                }
                if (ps == PrismPatcher.State.OUTDATED) {
                    return new PrismPatcher.Status(PrismPatcher.State.OUTDATED, "Patched (older version), update available", List.of());
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return new PrismPatcher.Status(PrismPatcher.State.UNPATCHED, "Not patched", List.of());
    }

    public static Path backupOf(Path app) {
        return app.resolveSibling(app.getFileName() + ".vellum-orig");
    }

    static String sh(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public static String launcherScript(Path appRun, Path dataDir) {
        StringBuilder sb = new StringBuilder("#!/bin/sh\n");
        if (dataDir == null) {
            sb.append("exec ").append(sh(appRun.toString())).append(" \"$@\"\n");
        } else {
            // Prism never reads a cached copy under this uid, and a "not modified" reply then leaves it with nothing to load.
            String host = PrismPatchSet.SITE_UID.substring(2, PrismPatchSet.SITE_UID.indexOf('/', 2));
            sb.append("rm -rf -- ").append(sh(dataDir.resolve("meta").resolve(host).toString())).append('\n');
            sb.append("case \" $* \" in\n  *\" -d \"*|*\" --dir \"*|*\" --dir=\"*) exec ").append(sh(appRun.toString())).append(" \"$@\" ;;\nesac\n");
            sb.append("exec ").append(sh(appRun.toString())).append(" -d ").append(sh(dataDir.toString())).append(" \"$@\"\n");
        }
        return sb.toString();
    }

    public static String desktopEntry(Path script, String icon, String categories) {
        return "[Desktop Entry]\nType=Application\nName=Prism Launcher (Vellum)\nComment=Prism Launcher with Vellum\nExec=" + DesktopEntries.quoteExec(script.toString())
                + " %U\nIcon=" + (icon.isEmpty() ? DEFAULT_ICON : icon) + "\nCategories=" + (categories.isEmpty() ? DEFAULT_CATEGORIES : categories)
                + "\nTerminal=false\nStartupWMClass=PrismLauncher\n";
    }

    static Path desktopPath(PrismLocator.Env env) {
        String x = env.vars().get("XDG_DATA_HOME");
        Path base = x == null || x.isBlank() ? env.home().resolve(".local").resolve("share") : Path.of(x);
        return base.resolve("applications").resolve(DESKTOP);
    }

    static void deleteTree(Path dir) {
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
        }
    }

    static void writeExecutable(Path file, String text) throws IOException {
        Fs.write(file, text.getBytes(StandardCharsets.UTF_8));
        try {
            Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
        } catch (UnsupportedOperationException ignored) {
        }
    }

    public static Report patch(Hosts hosts, String agent, PrismLocator.Candidate c, Pick pick, PrismLocator.Env env, boolean replaceOriginal,
            Progress progress) throws IOException {
        Path program = c.program();
        Map<String, Object> prev = readRecord(program);
        boolean wasReplaced = prev != null && Boolean.TRUE.equals(prev.get("replaced"));
        Path source = wasReplaced ? backupOf(program) : program;
        if (!Files.isRegularFile(source) || !isAppImage(source)) {
            throw new IOException(source + " is not an AppImage (it has no AppImage type 2 header), so it cannot be extracted.");
        }
        Report report = new Report();
        String sha = sha256(source);
        Path dir = folderOf(program);
        Path root = dir.resolve("squashfs-root");
        Path rec = dir.resolve(RECORD);
        Files.createDirectories(dir);
        Path binary = null;
        boolean reuse = prev != null && sha.equals(prev.get("appImageSha256")) && Files.isDirectory(root);
        if (reuse) {
            binary = locateProgram(root);
            reuse = binary != null && PrismPatcher.status(binary).state() == PrismPatcher.State.PATCHED;
        }
        if (reuse) {
            report.skipped("the extracted copy is already up to date: " + root);
        } else {
            if (prev != null && !sha.equals(prev.get("appImageSha256"))) {
                report.note("Prism was updated since the last patch, so the extraction and the patch are redone.");
            } else if (prev != null) {
                report.note("The earlier patch was made by an older version of this installer, so the extraction and the patch are redone.");
            }
            if (Files.exists(root)) {
                deleteTree(root);
            }
            if (!Files.isExecutable(source)) {
                throw new IOException(source + " is not executable. Run: chmod +x " + sh(source.toString()) + " and try again. The installer does not change the AppImage.");
            }
            progress.update("Extracting the AppImage, this takes a moment", 0.1);
            Path tmp = Files.createTempDirectory(dir, ".extract-");
            try {
                PrismProcs.Result r = env.runner().run(List.of(source.toString(), "--appimage-extract"), tmp, EXTRACT_TIMEOUT);
                if (r.timedOut()) {
                    throw new IOException("Extracting the AppImage took too long and was stopped.");
                }
                if (r.exit() != 0) {
                    String out = r.output().strip();
                    throw new IOException("Extracting the AppImage failed (exit " + r.exit() + ")" + (out.isEmpty() ? "." : ": " + tail(out)));
                }
                Path got = tmp.resolve("squashfs-root");
                if (!Files.isDirectory(got)) {
                    throw new IOException("The AppImage did not produce a squashfs-root folder.");
                }
                Files.move(got, root);
            } finally {
                deleteTree(tmp);
            }
            binary = locateProgram(root);
            if (binary == null) {
                deleteTree(root);
                throw new IOException("The extracted AppImage does not contain a Prism program this installer can patch (is it Prism 11.1.1?).");
            }
            report.note("Extracted the AppImage to " + root);
        }
        progress.update("Patching Prism", 0.5);
        PrismPatcher.Result pr = PrismPatcher.patch(binary, PrismFlow.installerVersion());
        for (String l : pr.lines()) {
            if (l.startsWith("Wrote ")) {
                report.note(l);
            } else {
                report.note(l);
            }
        }
        if (pr.changed()) {
            report.written().add(binary);
        }
        Path data = c.dataDir();
        if (pick != null) {
            if (data == null) {
                report.warn("No Prism data folder was found. The launcher uses Prism's default data folder, which may be a new empty one, and the Vellum client jar was not added to Prism's cache. "
                        + "Start Prism once with its usual data folder, close it, then patch again.");
            } else {
                report.merge(PrismMeta.seedClient(data, pick, hosts, agent, (m, f) -> progress.update(m, 0.55 + 0.3 * f)));
            }
        }
        progress.update("Creating the launcher", 0.9);
        Path script = program.toAbsolutePath().getParent().resolve(SCRIPT);
        String scriptText = launcherScript(root.resolve("AppRun"), data);
        writeExecutable(script, scriptText);
        report.wrote(script, "launcher script");
        Path desk = desktopPath(env);
        Files.createDirectories(desk.getParent());
        String deskText = desktopEntry(script, c.icon(), c.categories());
        Fs.write(desk, deskText.getBytes(StandardCharsets.UTF_8));
        report.wrote(desk, "menu entry \"Prism Launcher (Vellum)\"");
        boolean replaced = wasReplaced;
        Path backup = backupOf(program);
        if (replaceOriginal && !wasReplaced) {
            if (Files.exists(backup)) {
                throw new IOException(backup + " already exists. Move it away to use the replace option. Nothing else was changed after the launcher was created.");
            }
            if (!sha256(program).equals(sha)) {
                throw new IOException("The AppImage changed while patching. Try again.");
            }
            Files.move(program, backup, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            writeExecutable(program, scriptText);
            replaced = true;
            report.wrote(backup, "the original AppImage, moved here and verified");
            report.wrote(program, "script that starts the patched Prism (same name as the AppImage)");
        } else if (wasReplaced) {
            writeExecutable(program, scriptText);
            report.wrote(program, "script that starts the patched Prism (same name as the AppImage)");
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("formatVersion", 1L);
        r.put("appImage", program.toString());
        r.put("appImageSha256", sha);
        r.put("installerVersion", PrismFlow.installerVersion());
        r.put("time", Instant.now().toString());
        r.put("extractedRoot", root.toString());
        r.put("program", binary.toString());
        r.put("dataDir", data == null ? "" : data.toString());
        r.put("script", script.toString());
        r.put("scriptSha256", Fs.hex("SHA-256", scriptText.getBytes(StandardCharsets.UTF_8)));
        r.put("desktopEntry", desk.toString());
        r.put("desktopSha256", Fs.hex("SHA-256", deskText.getBytes(StandardCharsets.UTF_8)));
        r.put("replaced", replaced);
        Fs.write(rec, Js.write(r).getBytes(StandardCharsets.UTF_8));
        report.wrote(rec, "patch record");
        report.summary("Start Prism with " + script + " or the menu entry Prism Launcher (Vellum)." + (replaced ? " The old AppImage name starts it too." : "")
                + (data == null ? " No data folder was found, so it uses Prism's default one." : "") + " Details are in the log.");
        report.note("Start Prism with " + script + " or the menu entry Prism Launcher (Vellum). The original AppImage was "
                + (replaced ? "kept as " + backup + " and replaced by a script of the same name." : "not changed."));
        return report;
    }

    static String tail(String s) {
        String[] lines = s.split("\\R");
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, lines.length - 3); i < lines.length; i++) {
            sb.append(lines[i]).append(' ');
        }
        return sb.toString().strip();
    }

    static Path locateProgram(Path root) {
        List<Path> found = new ArrayList<>();
        PrismLocator.scan(root, 5, found);
        for (Path f : found) {
            if (PrismPatcher.status(f).state() != PrismPatcher.State.UNSUPPORTED) {
                return f;
            }
        }
        return null;
    }

    public static Report restore(PrismLocator.Candidate c) throws IOException {
        Path program = c.program();
        Map<String, Object> r = readRecord(program);
        if (r == null) {
            throw new IOException("There is no Vellum patch of this AppImage to restore.");
        }
        Report report = new Report();
        Path dir = folderOf(program);
        String sha = Js.str(r, "appImageSha256", true, "record");
        boolean replaced = Boolean.TRUE.equals(r.get("replaced"));
        Path backup = backupOf(program);
        if (replaced) {
            if (!Files.isRegularFile(backup) || !sha256(backup).equals(sha)) {
                throw new IOException("The saved original " + backup + " is missing or does not match the record. Nothing was changed.");
            }
            if (Files.exists(program) && !Fs.hex("SHA-256", Files.readAllBytes(program)).equals(r.get("scriptSha256"))) {
                throw new IOException(program + " is not the script this installer wrote, so it is not replaced. Nothing was changed.");
            }
            Fs.move(backup, program);
            report.note("Restored the original AppImage: " + program);
        }
        for (String key : List.of("script", "desktopEntry")) {
            Path f = Path.of(Js.str(r, key, true, "record"));
            String want = String.valueOf(r.get(key.equals("script") ? "scriptSha256" : "desktopSha256"));
            if (Files.isRegularFile(f)) {
                if (Fs.hex("SHA-256", Files.readAllBytes(f)).equals(want)) {
                    Files.delete(f);
                    report.note("Removed " + f);
                } else {
                    report.warn(f + " was changed after it was written, so it was left in place.");
                }
            }
        }
        Path root = Path.of(Js.str(r, "extractedRoot", true, "record")).toAbsolutePath().normalize();
        if (root.getParent().equals(dir.toAbsolutePath().normalize()) && Files.isDirectory(root)) {
            deleteTree(root);
            report.note("Removed the extracted copy " + root);
        }
        Files.deleteIfExists(dir.resolve(RECORD));
        try {
            Files.deleteIfExists(dir);
        } catch (IOException e) {
            report.warn(dir + " still holds other files and was left in place.");
        }
        report.note("The original AppImage was never modified." + (replaced ? "" : " Nothing in the AppImage file was changed."));
        return report;
    }
}
