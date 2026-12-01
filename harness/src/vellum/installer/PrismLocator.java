package vellum.installer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

public final class PrismLocator {
    public static final String FLATPAK_ID = "org.prismlauncher.PrismLauncher";

    public enum Kind {
        NATIVE("Native package"), USER("User install"), PORTABLE("Portable or tarball"), EXTRACTED_APPIMAGE("Extracted AppImage"),
        WINDOWS("Windows install"), MAC_APP("macOS app"), FLATPAK("Flatpak"), APPIMAGE("AppImage file"), CUSTOM("Chosen program");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public record Env(String osName, Path home, Path root, Map<String, String> vars, Predicate<Path> executable, Predicate<Path> writable) {
        public static Env system() {
            Map<String, String> v = new java.util.HashMap<>();
            for (String k : List.of("XDG_DATA_HOME", "LOCALAPPDATA", "ProgramFiles", "ProgramFiles(x86)", "APPDATA", "PRISMLAUNCHER_DATA_DIR")) {
                String s = System.getenv(k);
                if (s != null && !s.isBlank()) {
                    v.put(k, s);
                }
            }
            Path root = Path.of(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? System.getenv().getOrDefault("SystemDrive", "C:") + "\\" : "/");
            return new Env(System.getProperty("os.name", ""), Path.of(System.getProperty("user.home", ".")), root, v, Files::isExecutable, Files::isWritable);
        }

        public static Env of(String os, Path home, Path root, Map<String, String> vars) {
            return new Env(os, home, root, vars, Files::isExecutable, Files::isWritable);
        }

        public boolean windows() {
            return osName.toLowerCase(Locale.ROOT).contains("win");
        }

        public boolean mac() {
            String o = osName.toLowerCase(Locale.ROOT);
            return o.contains("mac") || o.contains("darwin");
        }

        String var(String k) {
            String s = vars.get(k);
            return s == null || s.isBlank() ? null : s;
        }
    }

    public record Candidate(Kind kind, String label, Path program, Path dataDir, String blocked, PrismPatcher.Status status) {
        public boolean canPatch() {
            return blocked == null && (status.state() == PrismPatcher.State.UNPATCHED || status.state() == PrismPatcher.State.PARTIAL);
        }

        public boolean patched() {
            return status.state() == PrismPatcher.State.PATCHED;
        }

        public String statusLine() {
            if (blocked != null) {
                return "Cannot patch: " + blocked;
            }
            return status.summary();
        }

        public String shortStatus() {
            if (blocked != null) {
                return "blocked";
            }
            return switch (status.state()) {
                case UNPATCHED -> "not patched";
                case PATCHED -> "patched";
                case PARTIAL -> "partly patched";
                case UNSUPPORTED -> "unsupported";
            };
        }

        @Override
        public String toString() {
            return kind.label + ", " + shortStatus() + ": " + (kind == Kind.FLATPAK ? "Flatpak install" : program.toString());
        }
    }

    private PrismLocator() {
    }

    private static Path under(Env env, String rel) {
        Path p = env.root();
        for (String part : rel.split("/")) {
            if (!part.isEmpty()) {
                p = p.resolve(part);
            }
        }
        return p;
    }

    private static boolean programName(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.equals("prismlauncher") || l.equals("prismlauncher.exe");
    }

    static void scan(Path dir, int depth, List<Path> out) {
        if (depth < 0 || !Files.isDirectory(dir) || out.size() > 64) {
            return;
        }
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> kids = s.sorted().toList();
            for (Path k : kids) {
                String n = k.getFileName().toString();
                if (Files.isRegularFile(k) && programName(n)) {
                    out.add(k);
                }
            }
            for (Path k : kids) {
                String n = k.getFileName().toString().toLowerCase(Locale.ROOT);
                if (Files.isDirectory(k) && (n.contains("prism") || List.of("bin", "shared", "squashfs-root", "usr", "lib", "lib64", "libexec").contains(n))) {
                    scan(k, depth - 1, out);
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static List<Path> searchDirs(Env env) {
        Path h = env.home();
        List<Path> d = new ArrayList<>();
        if (env.windows()) {
            String local = env.var("LOCALAPPDATA");
            d.add((local == null ? h.resolve("AppData").resolve("Local") : Path.of(local)).resolve("Programs").resolve("PrismLauncher"));
            for (String k : List.of("ProgramFiles", "ProgramFiles(x86)")) {
                if (env.var(k) != null) {
                    d.add(Path.of(env.var(k)).resolve("PrismLauncher"));
                }
            }
            d.add(h.resolve("PrismLauncher"));
            d.add(h.resolve("Downloads"));
            d.add(h.resolve("Desktop"));
            d.add(under(env, "PrismLauncher"));
        } else if (env.mac()) {
            d.add(under(env, "Applications"));
            d.add(h.resolve("Applications"));
            d.add(h.resolve("Downloads"));
        } else {
            for (String s : List.of("usr/bin", "usr/local/bin", "usr/lib/prismlauncher", "usr/lib64/prismlauncher", "opt/PrismLauncher",
                    "opt/prismlauncher", "opt/prism-launcher", "usr/lib/prism-launcher")) {
                d.add(under(env, s));
            }
            d.add(h.resolve(".local").resolve("bin"));
            d.add(h.resolve("bin"));
            d.add(h.resolve("PrismLauncher"));
            d.add(h.resolve("Downloads"));
            d.add(h.resolve("Applications"));
            d.add(h.resolve("Desktop"));
            d.add(h);
        }
        return d;
    }

    private static Kind classify(Env env, Path p) {
        String s = p.toString().replace('\\', '/');
        if (s.contains("/squashfs-root/")) {
            return Kind.EXTRACTED_APPIMAGE;
        }
        if (env.windows()) {
            return Kind.WINDOWS;
        }
        if (s.contains(".app/Contents/MacOS")) {
            return Kind.MAC_APP;
        }
        if (s.contains("/flatpak/app/" + FLATPAK_ID)) {
            return Kind.FLATPAK;
        }
        Path root = env.root();
        if (p.startsWith(root.resolve("usr")) || p.startsWith(root.resolve("opt"))) {
            return Kind.NATIVE;
        }
        if (p.startsWith(env.home().resolve(".local")) && !s.contains("/PrismLauncher")) {
            return Kind.USER;
        }
        return Kind.PORTABLE;
    }

    public static Path rootPathOf(Env env, Path program) {
        Path bin = program.toAbsolutePath().getParent();
        if (env.windows()) {
            return bin;
        }
        if (env.mac()) {
            return bin.getParent() == null ? bin : bin.getParent().getParent() == null ? bin.getParent() : bin.getParent().getParent();
        }
        return bin.getParent() == null ? bin : bin.getParent();
    }

    public static Path dataDirFor(Env env, Path program) {
        if (!env.mac()) {
            Path root = rootPathOf(env, program);
            if (Files.isDirectory(root.resolve("UserData"))) {
                return root.resolve("UserData");
            }
            if (Files.exists(root.resolve("portable.txt"))) {
                return root;
            }
        }
        String over = env.var("PRISMLAUNCHER_DATA_DIR");
        if (over != null && Files.isDirectory(Path.of(over))) {
            return Path.of(over).toAbsolutePath().normalize();
        }
        Path h = env.home();
        Path std;
        if (env.windows()) {
            String a = env.var("APPDATA");
            std = (a == null ? h.resolve("AppData").resolve("Roaming") : Path.of(a)).resolve("PrismLauncher");
        } else if (env.mac()) {
            std = h.resolve("Library").resolve("Application Support").resolve("PrismLauncher");
        } else {
            String x = env.var("XDG_DATA_HOME");
            std = (x == null ? h.resolve(".local").resolve("share") : Path.of(x)).resolve("PrismLauncher");
        }
        if (Files.isDirectory(std) && (Files.exists(std.resolve("prismlauncher.cfg")) || Files.isDirectory(std.resolve("instances"))
                || Files.isDirectory(std.resolve("meta")))) {
            return std.toAbsolutePath().normalize();
        }
        return Files.isDirectory(std) ? std.toAbsolutePath().normalize() : null;
    }

    public static Path defaultDataDir(Env env) {
        Path h = env.home();
        if (env.windows()) {
            String a = env.var("APPDATA");
            return (a == null ? h.resolve("AppData").resolve("Roaming") : Path.of(a)).resolve("PrismLauncher");
        }
        if (env.mac()) {
            return h.resolve("Library").resolve("Application Support").resolve("PrismLauncher");
        }
        String x = env.var("XDG_DATA_HOME");
        return (x == null ? h.resolve(".local").resolve("share") : Path.of(x)).resolve("PrismLauncher");
    }

    private static Candidate build(Env env, Kind kind, Path program) {
        Path p = program.toAbsolutePath().normalize();
        String blocked = null;
        if (kind == Kind.FLATPAK) {
            blocked = "Flatpak installs are read-only, so Prism cannot be patched there. Use the native package or the portable tarball instead.";
        } else if (kind == Kind.APPIMAGE) {
            blocked = "An .AppImage file is a read-only image. Extract it with: " + p.getFileName()
                    + " --appimage-extract, then choose the squashfs-root folder, or use the portable tarball.";
        } else if (!env.writable().test(p) || !env.writable().test(p.getParent())) {
            blocked = p + " is not writable for you (it needs permission, for example a system folder). Run the installer with permission to write there.";
        }
        PrismPatcher.Status st = kind == Kind.FLATPAK || kind == Kind.APPIMAGE
                ? new PrismPatcher.Status(PrismPatcher.State.UNSUPPORTED, "Cannot patch", List.of()) : PrismPatcher.status(p);
        Path data = kind == Kind.FLATPAK ? null : dataDirFor(env, p);
        String label = kind == Kind.FLATPAK ? "Prism Launcher (Flatpak)" : "Prism Launcher " + p;
        return new Candidate(kind, label, p, data, blocked, st);
    }

    public static Candidate rebuild(Env env, Candidate c) {
        return build(env, c.kind(), c.program());
    }

    public static List<Candidate> detect(Env env) {
        List<Candidate> out = new ArrayList<>();
        List<Path> seen = new ArrayList<>();
        for (Path dir : searchDirs(env)) {
            List<Path> found = new ArrayList<>();
            boolean wide = dir.equals(env.home()) || dir.getFileName() != null && List.of("downloads", "desktop", "applications").contains(dir.getFileName().toString().toLowerCase(Locale.ROOT));
            if (env.mac() && dir.getFileName() != null && dir.getFileName().toString().equals("Applications")) {
                for (String app : List.of("Prism Launcher.app", "PrismLauncher.app")) {
                    Path p = dir.resolve(app).resolve("Contents").resolve("MacOS").resolve("prismlauncher");
                    if (Files.isRegularFile(p)) {
                        found.add(p);
                    }
                }
            } else {
                scan(dir, wide ? 4 : 3, found);
            }
            for (Path p : found) {
                Path n = p.toAbsolutePath().normalize();
                if (seen.contains(n) || !env.windows() && !env.mac() && !env.executable().test(n)) {
                    continue;
                }
                seen.add(n);
                out.add(build(env, classify(env, n), n));
            }
        }
        flatpak(env, out);
        appImages(env, out, seen);
        return out;
    }

    private static void flatpak(Env env, List<Candidate> out) {
        if (env.windows() || env.mac()) {
            return;
        }
        for (Path p : List.of(under(env, "var/lib/flatpak/app/" + FLATPAK_ID), env.home().resolve(".local/share/flatpak/app/" + FLATPAK_ID),
                env.home().resolve(".var/app/" + FLATPAK_ID))) {
            if (Files.isDirectory(p)) {
                out.add(build(env, Kind.FLATPAK, p));
                return;
            }
        }
    }

    private static void appImages(Env env, List<Candidate> out, List<Path> seen) {
        if (env.windows() || env.mac()) {
            return;
        }
        for (Path dir : List.of(env.home(), env.home().resolve("Downloads"), env.home().resolve("Applications"), env.home().resolve("Desktop"),
                env.home().resolve(".local").resolve("bin"), env.home().resolve("bin"))) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> s = Files.list(dir)) {
                for (Path f : (Iterable<Path>) s.sorted()::iterator) {
                    String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (Files.isRegularFile(f) && n.contains("prism") && n.endsWith(".appimage")) {
                        out.add(build(env, Kind.APPIMAGE, f));
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }
    }

    public static Candidate choose(Env env, Path picked) throws IOException {
        Path p = picked.toAbsolutePath().normalize();
        String lower = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (Files.isRegularFile(p)) {
            if (lower.endsWith(".appimage")) {
                return build(env, Kind.APPIMAGE, p);
            }
            return build(env, classifyChosen(env, p), p);
        }
        if (!Files.isDirectory(p)) {
            throw new IOException(p + " does not exist.");
        }
        if (p.toString().replace('\\', '/').contains("/flatpak/app/" + FLATPAK_ID) || p.endsWith(".var/app/" + FLATPAK_ID)) {
            return build(env, Kind.FLATPAK, p);
        }
        List<Path> found = new ArrayList<>();
        scan(p, 2, found);
        if (found.isEmpty()) {
            try (Stream<Path> s = Files.list(p)) {
                for (Path f : (Iterable<Path>) s.sorted()::iterator) {
                    if (Files.isDirectory(f)) {
                        scan(f, 1, found);
                    }
                }
            }
        }
        if (found.isEmpty()) {
            throw new IOException("No Prism program (prismlauncher) was found in " + p + " or two levels below it.");
        }
        for (Path f : found) {
            if (PrismPatcher.status(f).state() != PrismPatcher.State.UNSUPPORTED) {
                return build(env, classifyChosen(env, f), f);
            }
        }
        return build(env, classifyChosen(env, found.get(0)), found.get(0));
    }

    private static Kind classifyChosen(Env env, Path p) {
        Kind k = classify(env, p);
        return k == Kind.PORTABLE && !Files.exists(rootPathOf(env, p).resolve("UserData")) && !Files.exists(rootPathOf(env, p).resolve("portable.txt"))
                ? Kind.CUSTOM : k;
    }
}
