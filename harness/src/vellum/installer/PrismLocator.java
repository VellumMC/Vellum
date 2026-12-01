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
        WINDOWS("Windows install"), MAC_APP("macOS app"), FLATPAK("Flatpak"), APPIMAGE("AppImage"), CUSTOM("Chosen program");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public record Env(String osName, Path home, Path root, Map<String, String> vars, Predicate<Path> executable, Predicate<Path> writable,
            PrismProcs.Reader procs, PrismProcs.Runner runner) {
        public Env(String osName, Path home, Path root, Map<String, String> vars, Predicate<Path> executable, Predicate<Path> writable) {
            this(osName, home, root, vars, executable, writable, PrismProcs.none(), PrismProcs.noRunner());
        }

        public static Env system() {
            Map<String, String> v = new java.util.HashMap<>();
            for (String k : List.of("XDG_DATA_HOME", "LOCALAPPDATA", "ProgramFiles", "ProgramFiles(x86)", "APPDATA", "PRISMLAUNCHER_DATA_DIR")) {
                String s = System.getenv(k);
                if (s != null && !s.isBlank()) {
                    v.put(k, s);
                }
            }
            boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
            Path root = Path.of(win ? System.getenv().getOrDefault("SystemDrive", "C:") + "\\" : "/");
            Env base = new Env(System.getProperty("os.name", ""), Path.of(System.getProperty("user.home", ".")), root, v, Files::isExecutable,
                    Files::isWritable, null, PrismProcs.system());
            return base;
        }

        public static Env of(String os, Path home, Path root, Map<String, String> vars) {
            return new Env(os, home, root, vars, Files::isExecutable, Files::isWritable);
        }

        public Env withProcs(PrismProcs.Reader r) {
            return new Env(osName, home, root, vars, executable, writable, r, runner);
        }

        public Env withRunner(PrismProcs.Runner r) {
            return new Env(osName, home, root, vars, executable, writable, procs, r);
        }

        public PrismProcs.Reader reader() {
            return procs == null ? PrismProcs.forOs(this) : procs;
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

    public record Candidate(Kind kind, String label, Path program, Path dataDir, String blocked, PrismPatcher.Status status, List<String> sources,
            String dataSource, boolean running, long pid, String icon, String categories, String text, Path home) {
        public Candidate(Kind kind, String label, Path program, Path dataDir, String blocked, PrismPatcher.Status status) {
            this(kind, label, program, dataDir, blocked, status, List.of(), "", false, 0, "", "", "", null);
        }

        public boolean canPatch() {
            return blocked == null && !running && (status.state() == PrismPatcher.State.UNPATCHED || status.state() == PrismPatcher.State.PARTIAL
                    || status.state() == PrismPatcher.State.OUTDATED);
        }

        public boolean patched() {
            return status.state() == PrismPatcher.State.PATCHED;
        }

        public boolean usable() {
            return blocked == null && status.state() != PrismPatcher.State.UNSUPPORTED;
        }

        public String statusLine() {
            return PrismFlow.describe(this);
        }

        public String shortStatus() {
            if (blocked != null) {
                return "blocked";
            }
            return switch (status.state()) {
                case UNPATCHED -> "not patched";
                case PATCHED -> "patched";
                case PARTIAL -> kind == Kind.APPIMAGE ? "update available" : "partly patched";
                case UNSUPPORTED -> "unsupported";
                case OUTDATED -> "older patch, update available";
            };
        }

        public Candidate withRunning(boolean r, long p) {
            return new Candidate(kind, label, program, dataDir, blocked, status, sources, dataSource, r, p, icon, categories, text, home);
        }

        public Candidate withText(String t) {
            return new Candidate(kind, label, program, dataDir, blocked, status, sources, dataSource, running, pid, icon, categories, t, home);
        }

        @Override
        public String toString() {
            if (!text.isEmpty()) {
                return text;
            }
            return kind.label + (running ? ", running" : "") + ", " + shortStatus() + (kind == Kind.FLATPAK ? "" : ": " + program);
        }
    }

    private static final class Acc {
        Path program;
        Kind kind;
        final List<String> sources = new ArrayList<>();
        Path data;
        int rank = 99;
        String dataSource = "";
        boolean running;
        long pid;
        boolean mountOnly;
        String icon = "";
        String categories = "";

        void source(String s) {
            if (!sources.contains(s)) {
                sources.add(s);
            }
        }

        void data(Path d, int r, String why) {
            if (d != null && r < rank) {
                data = d;
                rank = r;
                dataSource = why;
            }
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

    private static String shortPath(Env env, Path p) {
        if (p == null) {
            return "none yet";
        }
        Path h = env.home().toAbsolutePath().normalize();
        Path n = p.toAbsolutePath().normalize();
        return n.startsWith(h) && !n.equals(h) ? "~/" + h.relativize(n).toString().replace('\\', '/') : n.toString();
    }

    private static Candidate build(Env env, Acc a) {
        Path p = a.program.toAbsolutePath().normalize();
        Kind kind = a.kind;
        String blocked = null;
        PrismPatcher.Status st;
        if (kind == Kind.FLATPAK) {
            blocked = "Flatpak installs are read-only, so Prism cannot be patched there. Use the native package or the portable tarball instead.";
            st = new PrismPatcher.Status(PrismPatcher.State.UNSUPPORTED, "Cannot patch", List.of());
        } else if (a.mountOnly) {
            blocked = "Prism is running from a temporary AppImage mount, so the AppImage file is unknown. Close Prism and look again.";
            st = new PrismPatcher.Status(PrismPatcher.State.UNSUPPORTED, "Cannot patch", List.of());
        } else if (kind == Kind.APPIMAGE) {
            st = AppImageFlow.status(p);
            if (!env.writable().test(p.getParent())) {
                blocked = p.getParent() + " is not writable for you, so the patched copy cannot be created next to the AppImage. Run the installer with permission to write there.";
            }
        } else {
            st = PrismPatcher.status(p);
            if (!env.writable().test(p) || !env.writable().test(p.getParent())) {
                blocked = p + " is not writable for you (it needs permission, for example a system folder). Run the installer with permission to write there.";
            }
        }
        if (kind != Kind.FLATPAK) {
            resolveData(env, a, p);
        }
        String label = kind == Kind.FLATPAK ? "Prism Launcher (Flatpak)" : "Prism Launcher " + p;
        Candidate c = new Candidate(kind, label, p, kind == Kind.FLATPAK ? null : a.data, blocked, st, List.copyOf(a.sources), a.dataSource, a.running,
                a.pid, a.icon, a.categories, "", env.home());
        return c.withText(describeLine(env, c));
    }

    private static final Map<Path, Object[]> REMEMBERED = new java.util.HashMap<>();

    public static synchronized void forgetSession() {
        REMEMBERED.clear();
    }

    private static boolean looksLikeData(Path d) {
        return Files.isDirectory(d) && (Files.isRegularFile(d.resolve("prismlauncher.cfg")) || Files.isDirectory(d.resolve("instances")));
    }

    private static synchronized void resolveData(Env env, Acc a, Path p) {
        Path dir = p.getParent();
        if (a.rank > 3 && dir != null) {
            for (String n : a.kind == Kind.APPIMAGE ? List.of("data") : List.of("data", "UserData")) {
                Path d = dir.resolve(n);
                if (looksLikeData(d)) {
                    a.data(d.toAbsolutePath().normalize(), 3, "next to the program");
                    break;
                }
            }
        }
        if (a.rank > 4 && a.kind != Kind.APPIMAGE) {
            Path d = dataDirFor(env, p);
            Path std = standardData(env);
            if (d != null && !d.equals(std) && !d.equals(envOverride(env))) {
                a.data(d, 4, "portable layout");
            }
        }
        Path over = envOverride(env);
        if (a.rank > 5 && over != null) {
            a.data(over, 5, "environment");
        }
        if (a.rank > 6) {
            Path std = standardData(env);
            if (std != null) {
                a.data(std, 6, "standard location");
            }
        }
        Object[] mem = REMEMBERED.get(p);
        if (a.data != null && a.rank <= 3 && (mem == null || a.rank <= (int) mem[1])) {
            REMEMBERED.put(p, new Object[]{a.data, a.rank, a.dataSource});
        } else if (mem != null && (a.data == null || a.rank > (int) mem[1])) {
            a.data = (Path) mem[0];
            a.rank = (int) mem[1];
            a.dataSource = mem[2] + " (remembered)";
        }
    }

    private static Path envOverride(Env env) {
        String over = env.var("PRISMLAUNCHER_DATA_DIR");
        return over != null && Files.isDirectory(Path.of(over)) ? Path.of(over).toAbsolutePath().normalize() : null;
    }

    static String describeLine(Env env, Candidate c) {
        StringBuilder sb = new StringBuilder(c.kind().label);
        if (c.running()) {
            sb.append(", running");
        }
        sb.append(", ").append(c.shortStatus());
        if (c.kind() != Kind.FLATPAK) {
            sb.append(", data: ").append(shortPath(env, c.dataDir()));
        }
        return sb.toString();
    }

    public static Path standardData(Env env) {
        Path std = defaultDataDir(env);
        return Files.isDirectory(std) ? std.toAbsolutePath().normalize() : null;
    }

    public static Candidate rebuild(Env env, Candidate c) {
        Acc a = new Acc();
        a.program = c.program();
        a.kind = c.kind();
        a.sources.addAll(c.sources());
        a.data = c.dataDir();
        a.rank = c.dataDir() == null ? 99 : 0;
        a.dataSource = c.dataSource();
        a.running = c.running();
        a.pid = c.pid();
        a.icon = c.icon();
        a.categories = c.categories();
        return build(env, a);
    }

    public static List<Candidate> refreshRunning(Env env, List<Candidate> list) {
        List<PrismProcs.Proc> procs = env.reader().read();
        long self = ProcessHandle.current().pid();
        List<PrismProcs.Running> run = PrismProcs.findPrism(procs, self);
        List<Candidate> out = new ArrayList<>();
        for (Candidate c : list) {
            PrismProcs.Running m = null;
            for (PrismProcs.Running r : run) {
                if (r.program().toAbsolutePath().normalize().equals(c.program())) {
                    m = r;
                }
            }
            boolean running = m != null;
            long pid = m == null ? 0 : m.pid();
            if (c.kind() == Kind.APPIMAGE) {
                Path root = AppImageFlow.extractedRoot(c.program());
                for (PrismProcs.Running r : run) {
                    if (r.program().toAbsolutePath().normalize().startsWith(root)) {
                        running = true;
                        pid = pid == 0 ? r.pid() : pid;
                    }
                }
                for (PrismProcs.Proc p : procs) {
                    if (p.pid() != self && AppImageFlow.runsFrom(p, root)) {
                        running = true;
                        pid = pid == 0 ? p.pid() : pid;
                    }
                }
            }
            Candidate n = c.withRunning(running, pid);
            out.add(n.withText(describeLine(env, n)));
        }
        return out;
    }

    private static Acc acc(Map<Path, Acc> map, Path program, Kind kind) {
        Path n = program.toAbsolutePath().normalize();
        Acc a = map.get(n);
        if (a == null) {
            a = new Acc();
            a.program = n;
            a.kind = kind;
            map.put(n, a);
        } else if (a.kind == Kind.CUSTOM || a.kind == Kind.PORTABLE) {
            a.kind = kind == Kind.CUSTOM ? a.kind : kind;
        }
        return a;
    }

    private static boolean isAppImageFile(Path f) {
        String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
        return Files.isRegularFile(f) && n.contains("prism") && n.endsWith(".appimage");
    }

    private static List<Path> appImageDirs(Env env) {
        Path h = env.home();
        return List.of(h.resolve("Applications"), h.resolve("Downloads"), h.resolve(".local").resolve("bin"), h.resolve("bin"), h.resolve("Desktop"),
                under(env, "opt"));
    }

    private static void scanAppImages(Path dir, int depth, List<Path> out) {
        if (depth < 0 || !Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> s = Files.list(dir)) {
            for (Path f : (Iterable<Path>) s.sorted()::iterator) {
                if (isAppImageFile(f)) {
                    out.add(f);
                } else if (Files.isDirectory(f) && depth > 0 && !Files.isSymbolicLink(f)) {
                    scanAppImages(f, depth - 1, out);
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static List<Path> desktopDirs(Env env) {
        List<Path> d = new ArrayList<>();
        String x = env.var("XDG_DATA_HOME");
        d.add((x == null ? env.home().resolve(".local").resolve("share") : Path.of(x)).resolve("applications"));
        d.add(env.home().resolve(".local").resolve("share").resolve("applications"));
        d.add(under(env, "usr/share/applications"));
        d.add(under(env, "usr/local/share/applications"));
        d.add(env.home().resolve(".local/share/flatpak/exports/share/applications"));
        d.add(under(env, "var/lib/flatpak/exports/share/applications"));
        return d;
    }

    public static List<Candidate> detect(Env env) {
        Map<Path, Acc> map = new java.util.LinkedHashMap<>();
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
                if (backupLike(n)) {
                    continue;
                }
                if (!env.windows() && !env.mac() && !env.executable().test(n)) {
                    continue;
                }
                acc(map, n, classify(env, n)).source("found on disk");
            }
        }
        if (!env.windows() && !env.mac()) {
            for (Path dir : appImageDirs(env)) {
                List<Path> files = new ArrayList<>();
                scanAppImages(dir, 2, files);
                for (Path f : files) {
                    if (backupLike(f)) {
                        continue;
                    }
                    acc(map, f, Kind.APPIMAGE).source("found on disk");
                }
            }
        }
        if (!env.windows() && !env.mac()) {
            for (Path dir : List.of(under(env, "var/lib/flatpak/app/" + FLATPAK_ID), env.home().resolve(".local/share/flatpak/app/" + FLATPAK_ID))) {
                if (Files.isDirectory(dir)) {
                    acc(map, dir, Kind.FLATPAK).source("Flatpak folder");
                    break;
                }
            }
        }
        for (DesktopEntries.Entry e : DesktopEntries.read(desktopDirs(env))) {
            String prog = e.program(env.home());
            if (e.flatpak(env.home())) {
                Path fp = env.home().resolve(".var/app/" + FLATPAK_ID);
                acc(map, fp, Kind.FLATPAK).source("desktop entry " + e.file().getFileName());
                continue;
            }
            if (prog == null || !prog.contains("/") && !prog.contains("\\")) {
                continue;
            }
            Path pp = Path.of(prog);
            if (!pp.isAbsolute() || !Files.exists(pp)) {
                continue;
            }
            Kind k = pp.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".appimage") ? Kind.APPIMAGE : classify(env, pp);
            if (k != Kind.APPIMAGE && !PrismProcs.isBinaryName(prog)) {
                continue;
            }
            Acc a = acc(map, pp, k);
            a.source("desktop entry " + e.file().getFileName());
            String d = e.dataDir(env.home());
            if (d != null) {
                a.data(PrismProcs.resolve(d, env.home()), 2, "desktop entry");
            }
            if (!e.icon().isEmpty() && a.icon.isEmpty()) {
                a.icon = e.icon();
            }
            if (!e.categories().isEmpty() && a.categories.isEmpty()) {
                a.categories = e.categories();
            }
        }
        List<PrismProcs.Proc> procs = env.reader().read();
        for (PrismProcs.Running r : PrismProcs.findPrism(procs, ProcessHandle.current().pid())) {
            Path pp = r.program();
            Kind k = pp.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".appimage") ? Kind.APPIMAGE : r.mountOnly() ? Kind.CUSTOM : classify(env, pp);
            Acc a = acc(map, pp, k);
            a.source("running");
            a.running = true;
            a.pid = r.pid();
            a.mountOnly = r.mountOnly();
            if (r.dataDir() != null) {
                a.data(r.dataDir(), 1, "process argument");
            }
        }
        boolean realRunning = map.values().stream().anyMatch(a -> a.running && !a.mountOnly);
        if (realRunning) {
            map.values().removeIf(a -> a.running && a.mountOnly);
        }
        fold(map, procs);
        List<Candidate> out = new ArrayList<>();
        for (Acc a : map.values()) {
            out.add(build(env, a));
        }
        out.sort((x, y) -> Integer.compare(order(x), order(y)));
        return out;
    }

    static boolean backupLike(Path p) {
        for (Path part : p) {
            String n = part.toString().toLowerCase(Locale.ROOT);
            if (n.contains("backup") || n.contains(".bak") || n.endsWith("-bak") || n.endsWith(".old") || n.endsWith("-old") || n.endsWith(".orig")
                    || n.endsWith(".vellum-orig") || n.endsWith(".zs-old")) {
                return true;
            }
        }
        return false;
    }

    private static void fold(Map<Path, Acc> map, List<PrismProcs.Proc> procs) {
        long self = ProcessHandle.current().pid();
        List<Path> drop = new ArrayList<>();
        for (Acc app : new ArrayList<>(map.values())) {
            if (app.kind != Kind.APPIMAGE) {
                continue;
            }
            Path root = AppImageFlow.extractedRoot(app.program);
            for (Acc other : map.values()) {
                if (other != app && other.program.startsWith(root)) {
                    app.running |= other.running;
                    if (other.running && app.pid == 0) {
                        app.pid = other.pid;
                    }
                    app.source("extracted copy");
                    if (other.data != null) {
                        app.data(other.data, Math.max(1, other.rank), other.dataSource);
                    }
                    drop.add(other.program);
                }
            }
            for (PrismProcs.Proc p : procs) {
                if (p.pid() != self && AppImageFlow.runsFrom(p, root)) {
                    app.running = true;
                    if (app.pid == 0) {
                        app.pid = p.pid();
                    }
                    app.source("running");
                }
            }
        }
        for (Path d : drop) {
            map.remove(d);
        }
    }

    private static int order(Candidate c) {
        int o = c.running() ? 0 : 1;
        if (c.kind() == Kind.FLATPAK || c.blocked() != null) {
            o += 4;
        }
        return o;
    }

    public static Candidate choose(Env env, Path picked) throws IOException {
        Path p = picked.toAbsolutePath().normalize();
        String lower = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
        Map<Path, Acc> map = new java.util.LinkedHashMap<>();
        if (Files.isRegularFile(p)) {
            Kind k = lower.endsWith(".appimage") ? Kind.APPIMAGE : classifyChosen(env, p);
            Acc a = acc(map, p, k);
            a.source("chosen");
            return refreshRunning(env, List.of(build(env, a))).get(0);
        }
        if (!Files.isDirectory(p)) {
            throw new IOException(p + " does not exist.");
        }
        if (p.toString().replace('\\', '/').contains("/flatpak/app/" + FLATPAK_ID) || p.endsWith(".var/app/" + FLATPAK_ID)) {
            Acc a = acc(map, p, Kind.FLATPAK);
            a.source("chosen");
            return build(env, a);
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
            List<Path> images = new ArrayList<>();
            scanAppImages(p, 2, images);
            if (!images.isEmpty()) {
                Acc a = acc(map, images.get(0), Kind.APPIMAGE);
                a.source("chosen");
                return refreshRunning(env, List.of(build(env, a))).get(0);
            }
            throw new IOException("No Prism program (prismlauncher or a Prism AppImage) was found in " + p + " or two levels below it.");
        }
        Path pick = found.get(0);
        for (Path f : found) {
            if (PrismPatcher.status(f).state() != PrismPatcher.State.UNSUPPORTED) {
                pick = f;
                break;
            }
        }
        Acc a = acc(map, pick, classifyChosen(env, pick));
        a.source("chosen");
        return refreshRunning(env, List.of(build(env, a))).get(0);
    }

    private static Kind classifyChosen(Env env, Path p) {
        Kind k = classify(env, p);
        return k == Kind.PORTABLE && !Files.exists(rootPathOf(env, p).resolve("UserData")) && !Files.exists(rootPathOf(env, p).resolve("portable.txt"))
                ? Kind.CUSTOM : k;
    }
}
