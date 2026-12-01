package vellum.installer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public final class PrismProcs {
    public record Proc(long pid, long ppid, List<String> args, Path exe, Path cwd) {
    }

    public record Result(int exit, String output, boolean timedOut) {
    }

    public record Running(Path program, Path dataDir, long pid, boolean mountOnly) {
    }

    public interface Reader {
        List<Proc> read();
    }

    public interface Runner {
        Result run(List<String> command, Path workDir, long timeoutMillis) throws IOException;
    }

    public static final long OUTPUT_CAP = 1 << 20;

    private PrismProcs() {
    }

    public static Runner noRunner() {
        return (c, d, t) -> {
            throw new IOException("No command runner is available here.");
        };
    }

    public static Runner system() {
        return (command, dir, timeout) -> {
            ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
            Map<String, String> env = pb.environment();
            String path = env.getOrDefault("PATH", "/usr/bin:/bin");
            String home = env.getOrDefault("HOME", "");
            String user = env.getOrDefault("USER", "");
            env.clear();
            env.put("PATH", path);
            if (!home.isEmpty()) {
                env.put("HOME", home);
            }
            if (!user.isEmpty()) {
                env.put("USER", user);
            }
            for (String keep : List.of("SystemRoot", "SYSTEMROOT", "TEMP", "TMP", "LANG")) {
                String v = System.getenv(keep);
                if (v != null) {
                    env.put(keep, v);
                }
            }
            if (dir != null) {
                pb.directory(dir.toFile());
            }
            Process p = pb.start();
            p.getOutputStream().close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread t = Thread.ofVirtual().start(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (out.size() < OUTPUT_CAP) {
                            out.write(buf, 0, Math.min(n, (int) OUTPUT_CAP - out.size()));
                        }
                    }
                } catch (IOException ignored) {
                }
            });
            try {
                boolean done = p.waitFor(timeout, TimeUnit.MILLISECONDS);
                if (!done) {
                    p.destroyForcibly();
                    p.waitFor(5, TimeUnit.SECONDS);
                    t.join(2000);
                    return new Result(-1, out.toString(StandardCharsets.UTF_8), true);
                }
                t.join(2000);
                return new Result(p.exitValue(), out.toString(StandardCharsets.UTF_8), false);
            } catch (InterruptedException e) {
                p.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", e);
            }
        };
    }

    public static Reader none() {
        return List::of;
    }

    public static Reader forOs(PrismLocator.Env env) {
        if (env.windows()) {
            return windows(env.runner());
        }
        if (env.mac()) {
            return ps(env.runner());
        }
        return () -> {
            Path proc = env.root().resolve("proc");
            if (Files.isDirectory(proc)) {
                return procFs(proc).read();
            }
            return ps(env.runner()).read();
        };
    }

    public static Reader procFs(Path procRoot) {
        return () -> {
            List<Proc> out = new ArrayList<>();
            try (Stream<Path> s = Files.list(procRoot)) {
                for (Path d : (Iterable<Path>) s.filter(p -> p.getFileName().toString().matches("\\d+"))::iterator) {
                    Proc p = readProc(d);
                    if (p != null) {
                        out.add(p);
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            }
            return out;
        };
    }

    static Proc readProc(Path d) {
        try {
            byte[] raw = Files.readAllBytes(d.resolve("cmdline"));
            if (raw.length == 0) {
                return null;
            }
            List<String> args = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < raw.length; i++) {
                if (raw[i] == 0) {
                    args.add(new String(raw, start, i - start, StandardCharsets.UTF_8));
                    start = i + 1;
                }
            }
            if (start < raw.length) {
                args.add(new String(raw, start, raw.length - start, StandardCharsets.UTF_8));
            }
            long pid = Long.parseLong(d.getFileName().toString());
            return new Proc(pid, parentOf(d), args, link(d.resolve("exe")), link(d.resolve("cwd")));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static long parentOf(Path d) {
        try {
            String stat = Files.readString(d.resolve("stat"), StandardCharsets.UTF_8);
            int close = stat.lastIndexOf(')');
            String[] f = stat.substring(close + 1).strip().split(" ");
            return Long.parseLong(f[1]);
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    static Path link(Path p) {
        try {
            return Files.readSymbolicLink(p);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static Reader ps(Runner runner) {
        return () -> {
            try {
                Result r = runner.run(List.of("ps", "-axo", "pid=,ppid=,args="), null, 10000);
                return r.exit() == 0 ? parsePs(r.output()) : List.of();
            } catch (IOException e) {
                return List.of();
            }
        };
    }

    public static List<Proc> parsePs(String text) {
        List<Proc> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String l = line.strip();
            String[] f = l.split("\\s+", 3);
            if (f.length < 3 || !f[0].matches("\\d+") || !f[1].matches("\\d+")) {
                continue;
            }
            out.add(new Proc(Long.parseLong(f[0]), Long.parseLong(f[1]), splitCommand(f[2]), null, null));
        }
        return out;
    }

    public static Reader windows(Runner runner) {
        return () -> {
            try {
                Result r = runner.run(List.of("powershell", "-NoProfile", "-Command",
                        "Get-CimInstance Win32_Process | Select-Object ProcessId,ParentProcessId,CommandLine | ConvertTo-Csv -NoTypeInformation"), null, 20000);
                if (r.exit() == 0 && !r.output().isBlank()) {
                    return parsePowerShell(r.output());
                }
                Result w = runner.run(List.of("wmic", "process", "get", "ProcessId,ParentProcessId,CommandLine", "/format:csv"), null, 20000);
                return w.exit() == 0 ? parseWmic(w.output()) : List.of();
            } catch (IOException e) {
                return List.of();
            }
        };
    }

    static List<String> csvLine(String line) {
        List<String> f = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') {
                    q = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                q = true;
            } else if (c == ',') {
                f.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        f.add(cur.toString());
        return f;
    }

    public static List<Proc> parsePowerShell(String text) {
        List<Proc> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            List<String> f = csvLine(line.strip());
            if (f.size() >= 3 && f.get(0).matches("\\d+") && f.get(1).matches("\\d+") && !f.get(2).isBlank()) {
                out.add(new Proc(Long.parseLong(f.get(0)), Long.parseLong(f.get(1)), splitCommand(f.get(2)), null, null));
            }
        }
        return out;
    }

    public static List<Proc> parseWmic(String text) {
        List<Proc> out = new ArrayList<>();
        List<String> header = null;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            List<String> f = csvLine(line.strip());
            if (header == null) {
                header = f;
                continue;
            }
            int ci = header.indexOf("CommandLine");
            int pi = header.indexOf("ProcessId");
            int ppi = header.indexOf("ParentProcessId");
            if (ci < 0 || pi < 0 || ppi < 0 || f.size() < header.size()) {
                continue;
            }
            if (f.get(pi).matches("\\d+") && f.get(ppi).matches("\\d+") && !f.get(ci).isBlank()) {
                out.add(new Proc(Long.parseLong(f.get(pi)), Long.parseLong(f.get(ppi)), splitCommand(f.get(ci)), null, null));
            }
        }
        return out;
    }

    public static List<String> splitCommand(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        boolean any = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                q = !q;
                any = true;
            } else if (Character.isWhitespace(c) && !q) {
                if (any || cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    any = false;
                }
            } else {
                cur.append(c);
            }
        }
        if (any || cur.length() > 0) {
            out.add(cur.toString());
        }
        return out;
    }

    public static String dataArg(List<String> args) {
        for (int i = 1; i < args.size(); i++) {
            String a = args.get(i);
            if ((a.equals("-d") || a.equals("--dir")) && i + 1 < args.size()) {
                return args.get(i + 1);
            }
            if (a.startsWith("--dir=") && a.length() > 6) {
                return a.substring(6);
            }
            if (a.startsWith("-d=") && a.length() > 3) {
                return a.substring(3);
            }
        }
        return null;
    }

    static boolean isAppImageName(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.endsWith(".appimage") && l.contains("prism");
    }

    static String fileName(String s) {
        String n = s.replace('\\', '/');
        return n.substring(n.lastIndexOf('/') + 1);
    }

    static boolean isMounted(String argv0) {
        String n = argv0.replace('\\', '/');
        return n.contains("/.mount_") && fileName(n).equalsIgnoreCase("prismlauncher");
    }

    static boolean isBinaryName(String argv0) {
        String f = fileName(argv0).toLowerCase(Locale.ROOT);
        return f.equals("prismlauncher") || f.equals("prismlauncher.exe");
    }

    static Path resolve(String s, Path cwd) {
        Path p = Path.of(s);
        if (!p.isAbsolute() && cwd != null) {
            p = cwd.resolve(p);
        }
        return p.normalize();
    }

    public static List<Running> findPrism(List<Proc> procs, long selfPid) {
        java.util.Map<Long, Proc> byPid = new java.util.HashMap<>();
        for (Proc p : procs) {
            byPid.put(p.pid(), p);
        }
        List<Running> out = new ArrayList<>();
        for (Proc p : procs) {
            if (p.pid() == selfPid || p.args().isEmpty()) {
                continue;
            }
            String argv0 = p.args().get(0);
            Path program = null;
            boolean mountOnly = false;
            String data = dataArg(p.args());
            Path dataBase = p.cwd();
            if (isMounted(argv0)) {
                Proc anc = byPid.get(p.ppid());
                int guard = 0;
                while (anc != null && guard++ < 8) {
                    if (!anc.args().isEmpty() && (isAppImageName(anc.args().get(0)) || anc.exe() != null && isAppImageName(anc.exe().toString()))) {
                        program = anc.exe() != null && isAppImageName(anc.exe().toString()) ? anc.exe() : resolve(anc.args().get(0), anc.cwd());
                        if (data == null) {
                            data = dataArg(anc.args());
                            dataBase = anc.cwd();
                        }
                        break;
                    }
                    anc = byPid.get(anc.ppid());
                }
                if (program == null) {
                    program = resolve(argv0, p.cwd());
                    mountOnly = true;
                }
            } else if (isAppImageName(argv0) || p.exe() != null && isAppImageName(p.exe().toString())) {
                program = p.exe() != null && isAppImageName(p.exe().toString()) ? p.exe() : resolve(argv0, p.cwd());
            } else if (isBinaryName(argv0)) {
                program = resolve(argv0, p.cwd());
            }
            if (program == null) {
                continue;
            }
            Path dataDir = data == null ? null : resolve(data, dataBase);
            boolean dup = false;
            for (int i = 0; i < out.size(); i++) {
                Running r = out.get(i);
                if (r.program().equals(program)) {
                    dup = true;
                    if (r.dataDir() == null && dataDir != null) {
                        out.set(i, new Running(program, dataDir, r.pid(), r.mountOnly()));
                    }
                }
            }
            if (!dup) {
                out.add(new Running(program, dataDir, p.pid(), mountOnly));
            }
        }
        return out;
    }
}
