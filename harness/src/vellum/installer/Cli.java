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
    private static final Set<String> VALUE_FLAGS = Set.of("--cli", "--mc", "--dir", "--out", "--version");
    private static final Set<String> SWITCHES = Set.of("--offline", "--download-server", "--accept-eula", "--list", "--help", "--prereleases");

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
                "  --render <file.png> [--theme dark|light] [--tab client|server] [--state idle|busy|success|error|browse|dropdown] [--scale 1|2]",
                "Exit code 0 means success.");
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, Hosts.fromEnvironment(), Bundled.fromResources());
    }

    public static int run(String[] args, PrintStream out, PrintStream err, Hosts hosts, Bundled bundled) {
        Map<String, String> values = new HashMap<>();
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
            if (!Set.of("client-official", "client-prism", "server").contains(mode)) {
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
                case "client-official" -> {
                    Path dir = values.containsKey("--dir") ? Path.of(values.get("--dir")) : DefaultDirs.minecraft();
                    report = OfficialInstall.install(hosts, USER_AGENT, pick, mc, dir, progress);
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
        } catch (IllegalArgumentException | IOException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            err.println("Error: " + e);
            return 1;
        }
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
