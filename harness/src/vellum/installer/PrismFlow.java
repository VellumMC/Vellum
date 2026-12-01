package vellum.installer;

import java.io.IOException;
import java.nio.file.Path;

public final class PrismFlow {
    public static final String STEPS = "Restart Prism, then Edit Instance, Version, Install Loader, Vellum.";
    public static final String CLOSE = "Close Prism before patching. Prism rewrites its cache when it closes, which can undo the version list written here.";

    private PrismFlow() {
    }

    public static String installerVersion() {
        String v = PrismFlow.class.getPackage() == null ? null : PrismFlow.class.getPackage().getImplementationVersion();
        return v == null ? "dev" : v;
    }

    public static final class Options {
        public final boolean replaceOriginal;
        public final boolean forceRunning;

        public Options(boolean replaceOriginal, boolean forceRunning) {
            this.replaceOriginal = replaceOriginal;
            this.forceRunning = forceRunning;
        }
    }

    public static final Options DEFAULTS = new Options(false, false);

    public static Report patch(Hosts hosts, String agent, PrismLocator.Candidate c, Pick pick, Progress progress) throws IOException {
        return patch(hosts, agent, c, pick, null, DEFAULTS, progress);
    }

    public static Report patch(Hosts hosts, String agent, PrismLocator.Candidate c, Pick pick, PrismLocator.Env env, Options opts,
            Progress progress) throws IOException {
        if (c.blocked() != null) {
            throw new IOException(c.blocked());
        }
        if (c.running() && !opts.forceRunning) {
            throw new PrismRunningException();
        }
        if (c.kind() == PrismLocator.Kind.APPIMAGE) {
            if (env == null) {
                throw new IOException("Patching an AppImage needs the system environment.");
            }
            Report report = new Report();
            report.note(CLOSE);
            report.merge(AppImageFlow.patch(hosts, agent, c, pick, env, opts.replaceOriginal, progress));
            GameEntry.install(env, report);
            report.note(STEPS);
            report.note("Prism may be running and cannot be checked from here. Restart it to see the change.");
            progress.update("Done", 1.0);
            return report;
        }
        Report report = new Report();
        report.note(CLOSE);
        progress.update("Patching Prism", 0.05);
        PrismPatcher.Result r = PrismPatcher.patch(c.program(), installerVersion());
        if (r.changed()) {
            report.wrote(r.file(), "patched Prism program");
            report.wrote(r.backup(), "backup of the original program");
            report.wrote(r.record(), "patch record");
        }
        for (String l : r.lines()) {
            if (!l.startsWith("Wrote ")) {
                report.note(l);
            }
        }
        if (pick != null) {
            Path data = c.dataDir();
            if (data == null) {
                report.warn("Prism has no data folder yet, so the Vellum version list was not written. Start Prism once, close it, then patch again.");
            } else {
                Report seeded = PrismMeta.seedClient(data, pick, hosts, agent, (m, f) -> progress.update(m, 0.1 + 0.85 * f));
                report.merge(seeded);
            }
        }
        GameEntry.install(env, report);
        report.note(STEPS);
        report.note("Prism may be running and cannot be checked from here. Restart it to see the change.");
        report.summary("Prism was patched. " + STEPS + " Details are in the log.");
        progress.update("Done", 1.0);
        return report;
    }

    static String shown(Path p, Path home) {
        if (home == null) {
            return p.toString();
        }
        Path h = home.toAbsolutePath().normalize();
        Path n = p.toAbsolutePath().normalize();
        return n.startsWith(h) && !n.equals(h) ? "~/" + h.relativize(n).toString().replace('\\', '/') : n.toString();
    }

    public static String describe(PrismLocator.Candidate c) {
        if (c.blocked() != null) {
            return "Cannot patch: " + c.blocked();
        }
        if (c.running()) {
            return "Prism is running. Close it, then press Patch Prism.";
        }
        boolean app = c.kind() == PrismLocator.Kind.APPIMAGE;
        PrismPatcher.State st = c.status().state();
        if (st == PrismPatcher.State.UNSUPPORTED) {
            return c.status().summary();
        }
        String data = c.dataDir() == null ? "" : " in " + shown(c.dataDir(), c.home());
        String noData = c.dataDir() == null && c.kind() != PrismLocator.Kind.FLATPAK
                ? " No data folder was found, so the launcher will use Prism's default data folder." : "";
        if (app) {
            Path dir = AppImageFlow.folderOf(c.program());
            if (st == PrismPatcher.State.PATCHED) {
                return "Patched. Start it with " + shown(dir.getParent().resolve(AppImageFlow.SCRIPT), c.home()) + " or the menu entry Prism Launcher (Vellum).";
            }
            String lead = st == PrismPatcher.State.PARTIAL ? "Prism was updated since the last patch. Patch will redo it: extract"
                    : st == PrismPatcher.State.OUTDATED ? "Patched (older version), update available. Patch will redo it: extract" : "Will extract";
            return lead + " the AppImage to " + shown(dir.resolve("squashfs-root"), c.home()) + ", patch it, add Vellum to Prism's version list" + data
                    + ", and add a launcher. The AppImage itself is not changed." + noData;
        }
        if (st == PrismPatcher.State.PATCHED) {
            return "Patched";
        }
        if (st == PrismPatcher.State.OUTDATED) {
            return "Patched (older version), update available. Patch will update it from the saved original" + data + ".";
        }
        if (st == PrismPatcher.State.PARTIAL) {
            return c.status().summary();
        }
        return "Will patch " + shown(c.program(), c.home()) + ", back up the original next to it, and add Vellum to Prism's version list" + data + ".";
    }

    public static Report restore(PrismLocator.Candidate c) throws IOException {
        return restore(c, false);
    }

    public static Report restore(PrismLocator.Candidate c, boolean forceRunning) throws IOException {
        if (c.running() && !forceRunning) {
            throw new PrismRunningException("Restore original");
        }
        if (c.kind() == PrismLocator.Kind.APPIMAGE) {
            Report report = new Report();
            report.merge(AppImageFlow.restore(c));
            report.note("The Vellum version list in Prism's cache was left in place. Restart Prism.");
            return report;
        }
        Report report = new Report();
        PrismPatcher.Result r = PrismPatcher.restore(c.program());
        for (String l : r.lines()) {
            report.note(l);
        }
        if (r.changed()) {
            report.wrote(r.file(), "original Prism program");
        }
        report.note("The Vellum version list in Prism's cache was left in place. Restart Prism.");
        report.summary("Restored. Restart Prism. Details are in the log.");
        return report;
    }
}
