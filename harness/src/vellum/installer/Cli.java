package vellum.installer;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Cli {
    public static final String USER_AGENT = "vellum-installer";
    private static final Set<String> VALUE_FLAGS = Set.of("--cli", "--mc", "--dir", "--out", "--version", "--prism", "--jar", "--url", "--release-time");
    private static final Set<String> SWITCHES = Set.of("--offline", "--download-server", "--accept-eula", "--list", "--help", "--prereleases", "--force-running",
            "--replace-original");

    private Cli() {
    }

    public static boolean wants(String[] args) {
        for (String a : args) {
            if (a.equals("--cli") || a.equals("--list") || a.equals("--help") || a.equals("-h")) {
                return true;
            }
        }
        return false;
    }

    public static String usage() {
        return String.join("\n",
                "Vellum Installer, command line",
                "  --list [--offline] [--prereleases]",
                "  --cli client-official --mc <minecraft> [--dir <game folder>] [--version <vellum>] [--offline]",
                "  --cli client-prism --out <folder> [--mc <minecraft>] [--version <vellum>] [--offline]",
                "  --cli server --dir <folder> [--mc <minecraft>] [--version <vellum>] [--offline] [--download-server --accept-eula]",
                "  --cli prism-status [--prism auto|<path>]",
                "  --cli prism-patch --prism auto|<path> [--mc <minecraft>] [--version <vellum>] [--offline] [--replace-original] [--force-running]",
                "  --cli prism-restore --prism <path>",
                "  --cli prism-site-meta --out <dir> --version <vellum> --mc <minecraft> [--mc ...] --jar <client jar> --url <https release url> [--release-time <time>]",
                "  --render <file.png> [--theme dark|light] [--tab client|server] [--state idle|busy|success|error|browse|dropdown] [--scale 1|2]",
                "Exit codes: 0 success, 1 error, 2 wrong arguments, 3 Prism is running (prism-patch, prism-restore).");
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, Hosts.fromEnvironment(), Bundled.fromResources());
    }

    public static int run(String[] args, PrintStream out, PrintStream err, Hosts hosts, Bundled bundled) {
        return run(args, out, err, hosts, bundled, PrismLocator.Env.system());
    }

    public static int run(String[] args, PrintStream out, PrintStream err, Hosts hosts, Bundled bundled, PrismLocator.Env env) {
        Map<String, String> values = new HashMap<>();
        List<String> mcList = new ArrayList<>();
        Set<String> flags = new java.util.HashSet<>();
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.equals("-h")) {
                flags.add("--help");
            } else if (VALUE_FLAGS.contains(a)) {
                if (i + 1 >= args.length || args[i + 1].startsWith("--")) {
                    problems.add(a + " needs a value");
                } else {
                    values.put(a, args[++i]);
                    if (a.equals("--mc")) {
                        mcList.add(args[i]);
                    }
                }
            } else if (SWITCHES.contains(a)) {
                flags.add(a);
            } else {
                problems.add("unknown argument " + a);
            }
        }
        if (!problems.isEmpty()) {
            err.println("Error: " + String.join("; ", problems));
            err.println(usage());
            return 2;
        }
        if (flags.contains("--help")) {
            out.println(usage());
            return 0;
        }
        try {
            String early = values.get("--cli");
            if ("prism-status".equals(early)) {
                return prismStatus(values.get("--prism"), env, out);
            }
            if ("prism-site-meta".equals(early)) {
                return siteMeta(values, mcList, out, err);
            }
            if ("prism-restore".equals(early)) {
                return prismRestore(values.get("--prism"), env, out, err, flags.contains("--force-running"));
            }
            Catalog catalog = Catalog.load(hosts, bundled, flags.contains("--offline"), USER_AGENT, m -> err.println("Note: " + m));
            if (flags.contains("--list")) {
                list(catalog, out, flags.contains("--prereleases"));
                return 0;
            }
            String mode = values.get("--cli");
            if (mode == null) {
                err.println("Error: nothing to do");
                err.println(usage());
                return 2;
            }
            if (!Set.of("client-official", "client-prism", "server", "prism-patch").contains(mode)) {
                err.println("Error: unknown mode " + mode);
                err.println(usage());
                return 2;
            }
            Pick pick = choose(catalog, values.get("--version"), flags.contains("--offline"));
            String mc = values.get("--mc");
            if (mc == null) {
                mc = pick.defaultMinecraft();
            }
            Progress progress = (m, f) -> {
            };
            Report report;
            switch (mode) {
                case "prism-patch" -> {
                    if (values.get("--prism") == null) {
                        err.println("Error: prism-patch needs --prism auto|<path>");
                        return 2;
                    }
                    PrismLocator.Candidate c = pickCandidate(values.get("--prism"), env);
                    report = PrismFlow.patch(hosts, USER_AGENT, c, pick, env, new PrismFlow.Options(flags.contains("--replace-original"),
                            flags.contains("--force-running")), progress);
                }
                case "client-official" -> {
                    Path dir = values.containsKey("--dir") ? Path.of(values.get("--dir")) : DefaultDirs.minecraft();
                    report = OfficialInstall.install(hosts, USER_AGENT, pick, mc, dir, progress);
                    GameEntry.install(env, report);
                }
                case "client-prism" -> {
                    if (!values.containsKey("--out")) {
                        err.println("Error: client-prism needs --out <folder>");
                        return 2;
                    }
                    report = PrismExport.export(hosts, USER_AGENT, pick, mc, Path.of(values.get("--out")), progress);
                }
                default -> {
                    if (!values.containsKey("--dir")) {
                        err.println("Error: server needs --dir <folder>");
                        return 2;
                    }
                    report = ServerInstall.install(hosts, USER_AGENT, pick, mc, Path.of(values.get("--dir")), flags.contains("--download-server"),
                            flags.contains("--accept-eula"), progress);
                }
            }
            out.println("Vellum " + pick.version() + " for Minecraft " + mc);
            out.println(report.text());
            out.println("Done.");
            return 0;
        } catch (PrismRunningException e) {
            err.println("Error: " + e.getMessage() + " Use --force-running to patch anyway.");
            return 3;
        } catch (IllegalArgumentException | IOException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            err.println("Error: " + e);
            return 1;
        }
    }

    static PrismLocator.Candidate pickCandidate(String arg, PrismLocator.Env env) throws IOException {
        if (arg == null || arg.equals("auto")) {
            List<PrismLocator.Candidate> all = PrismLocator.detect(env);
            List<PrismLocator.Candidate> usable = all.stream().filter(PrismLocator.Candidate::usable).toList();
            if (usable.size() == 1) {
                return usable.get(0);
            }
            if (usable.isEmpty()) {
                StringBuilder sb = new StringBuilder("No Prism program that can be patched was found.");
                for (PrismLocator.Candidate c : all) {
                    sb.append("\n  ").append(c.program()).append(": ").append(c.statusLine());
                }
                sb.append("\nUse --prism <path to the program or its folder>.");
                throw new IOException(sb.toString());
            }
            StringBuilder sb = new StringBuilder("Several Prism programs were found, choose one with --prism <path>:");
            for (PrismLocator.Candidate c : usable) {
                sb.append("\n  ").append(c.program());
            }
            throw new IOException(sb.toString());
        }
        return PrismLocator.choose(env, Path.of(arg));
    }

    static int siteMeta(Map<String, String> v, List<String> mcs, PrintStream out, PrintStream err) throws IOException {
        for (String k : List.of("--out", "--version", "--jar", "--url")) {
            if (!v.containsKey(k)) {
                err.println("Error: prism-site-meta needs " + k);
                return 2;
            }
        }
        if (mcs.isEmpty()) {
            err.println("Error: prism-site-meta needs at least one --mc");
            return 2;
        }
        Artifact a = PrismMeta.describeJar(Path.of(v.get("--jar")), v.get("--url"));
        Report r = PrismMeta.siteMetadata(Path.of(v.get("--out")), v.get("--version"), mcs, a,
                v.containsKey("--release-time") ? v.get("--release-time") : PrismMeta.now());
        out.println(r.text());
        out.println("Done.");
        return 0;
    }

    static int prismStatus(String arg, PrismLocator.Env env, PrintStream out) throws IOException {
        List<PrismLocator.Candidate> list = arg == null || arg.equals("auto") ? PrismLocator.detect(env) : List.of(PrismLocator.choose(env, Path.of(arg)));
        if (list.isEmpty()) {
            out.println("No Prism Launcher was found. Use --prism <path to the program or its folder>.");
            return 0;
        }
        for (PrismLocator.Candidate c : list) {
            out.println(c.kind().label + "\t" + c.program() + "\t" + c.statusLine() + (c.running() ? "\trunning" : "")
                    + "\tseen: " + String.join(", ", c.sources())
                    + (c.dataDir() == null ? "" : "\tdata " + c.dataDir() + (c.dataSource().isEmpty() ? "" : " (" + c.dataSource() + ")")));
        }
        return 0;
    }

    static int prismRestore(String arg, PrismLocator.Env env, PrintStream out, PrintStream err, boolean force) throws IOException {
        if (arg == null || arg.equals("auto")) {
            err.println("Error: prism-restore needs --prism <path>");
            return 2;
        }
        Report r = PrismFlow.restore(PrismLocator.choose(env, Path.of(arg)), force);
        GameEntry.remove(env, r);
        out.println(r.text());
        out.println("Done.");
        return 0;
    }

    static Pick choose(Catalog catalog, String version, boolean offline) throws IOException {
        if (version != null) {
            Pick p = catalog.find(version);
            if (p == null) {
                throw new IOException("Vellum " + version + " is not available" + (offline ? " offline" : "") + ". Use --list.");
            }
            return p;
        }
        Pick p = catalog.preferred(false);
        if (p == null) {
            throw new IOException("No Vellum version is available. Use --list.");
        }
        return p;
    }

    static void list(Catalog catalog, PrintStream out, boolean prereleases) {
        List<Pick> picks = catalog.picks(prereleases);
        if (picks.isEmpty()) {
            out.println("No versions available.");
        }
        for (Pick p : picks) {
            out.println(p.version() + "\t" + p.type() + (p.bundled() ? "\tbundled" : "") + "\tMinecraft " + String.join(", ", p.minecraft()));
        }
    }
}
