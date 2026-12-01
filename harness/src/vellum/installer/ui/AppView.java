package vellum.installer.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import vellum.installer.Bundled;
import vellum.installer.Catalog;
import vellum.installer.DefaultDirs;
import vellum.installer.Hosts;
import vellum.installer.OfficialInstall;
import vellum.installer.Palette;
import vellum.installer.Pick;
import vellum.installer.PrismExport;
import vellum.installer.PrismFlow;
import vellum.installer.PrismLocator;
import vellum.installer.Progress;
import vellum.installer.Report;
import vellum.installer.ServerInstall;

public final class AppView implements Scene.Layout {
    public static final float WIDTH = 720f;
    public static final float HEIGHT = 720f;
    public static final float MIN_WIDTH = 640f;
    public static final float MIN_HEIGHT = 680f;
    public static final float MAX_COLUMN = 760f;
    public static final String AGENT = "vellum-installer";

    public interface Loader {
        Catalog load(Hosts hosts, Bundled bundled, java.util.function.Consumer<String> warn) throws java.io.IOException;
    }

    private final Scene scene;
    private final Hosts hosts;
    private final Bundled bundled;
    private final Executor worker;
    private final PrismLocator.Env env;
    private List<PrismLocator.Candidate> candidates = new ArrayList<>();
    private Catalog catalog;
    private boolean updating;
    private boolean busy;

    public final Logo logo;
    public final Label title;
    public final Label chip;
    public final Button theme;
    public final Panel card;
    public final Label capVersion;
    public final Label capMc;
    public final Dropdown versions;
    public final Dropdown minecraft;
    public final Check prereleases;
    public final Tabs tabs;
    public final Radio official;
    public final Radio prism;
    public final Radio exportFiles;
    public final Dropdown prismSelect;
    public final Button prismChoose;
    public final Label prismCaption;
    public final Label prismStatus;
    public final Button prismRestore;
    public final Label prismNote;
    public final Check prismReplace;
    public final Label clientCaption;
    public final Field clientDir;
    public final Button browseClient;
    public final Label serverCaption;
    public final Field serverDir;
    public final Button browseServer;
    public final Check eula;
    public final Button eulaLink;
    public final Check download;
    public final Button install;
    public final Bar bar;
    public final Message message;
    public final Log log;
    public final Browser browser;

    public AppView(Scene scene, Hosts hosts, Bundled bundled, Executor worker, PrismLocator.Env env) {
        this.scene = scene;
        this.hosts = hosts;
        this.bundled = bundled;
        this.worker = worker;
        this.env = env;
        logo = scene.add(new Logo(scene, "logo"));
        title = scene.add(new Label(scene, "title", "Vellum Installer", Label.Role.TITLE));
        chip = scene.add(new Label(scene, "chip", " ", Label.Role.CHIP));
        theme = scene.add(new Button(scene, "theme", "Light theme", Button.Style.FLAT));
        card = scene.add(new Panel(scene, "card", false, true));
        capVersion = scene.add(new Label(scene, "cap-version", "Vellum version", Label.Role.CAPTION));
        capMc = scene.add(new Label(scene, "cap-minecraft", "Minecraft", Label.Role.CAPTION));
        versions = scene.add(new Dropdown(scene, "versions"));
        minecraft = scene.add(new Dropdown(scene, "minecraft"));
        prereleases = scene.add(new Check(scene, "prereleases", "Show prereleases"));
        tabs = scene.add(new Tabs(scene, "tabs", List.of("Client", "Server")));
        Radio.Group group = new Radio.Group();
        official = scene.add(new Radio(scene, "official", "Official launcher", group));
        prism = scene.add(new Radio(scene, "prism", "Prism Launcher (patch)", group));
        exportFiles = scene.add(new Radio(scene, "export", "Export files", group));
        prismCaption = scene.add(new Label(scene, "prism-caption", "Prism", Label.Role.CAPTION));
        prismSelect = scene.add(new Dropdown(scene, "prism-select"));
        prismChoose = scene.add(new Button(scene, "prism-choose", "Choose Prism...", Button.Style.FLAT));
        prismStatus = scene.add(new Label(scene, "prism-status", " ", Label.Role.BODY).lines(2));
        prismRestore = scene.add(new Button(scene, "prism-restore", "Restore original", Button.Style.FLAT));
        prismReplace = scene.add(new Check(scene, "prism-replace", "Also use Vellum Prism when I start Prism the old way"));
        prismNote = scene.add(new Label(scene, "prism-note", "Restart Prism, then Edit Instance, Version, Install Loader, Vellum.", Label.Role.CAPTION).lines(2));
        clientCaption = scene.add(new Label(scene, "client-caption", "Game folder", Label.Role.CAPTION));
        clientDir = scene.add(new Field(scene, "client-dir"));
        browseClient = scene.add(new Button(scene, "browse-client", "Browse", Button.Style.FLAT));
        serverCaption = scene.add(new Label(scene, "server-caption", "Server folder", Label.Role.CAPTION));
        serverDir = scene.add(new Field(scene, "server-dir"));
        browseServer = scene.add(new Button(scene, "browse-server", "Browse", Button.Style.FLAT));
        eula = scene.add(new Check(scene, "eula", "I have read and agree to the Minecraft EULA"));
        eulaLink = scene.add(new Button(scene, "eula-link", "Read the EULA", Button.Style.LINK));
        download = scene.add(new Check(scene, "download", "Download the Minecraft server (server.jar) from Mojang if it is missing"));
        install = scene.add(new Button(scene, "install", "Install", Button.Style.PRIMARY));
        bar = scene.add(new Bar(scene, "bar"));
        message = scene.add(new Message(scene, "message"));
        log = scene.add(new Log(scene, "log"));
        browser = scene.add(new Browser(scene, "browser"));
        wire();
        scene.setLayout(this);
    }

    private void wire() {
        clientDir.setText(DefaultDirs.minecraft().toString());
        serverDir.placeholder("Choose or paste a folder");
        clientDir.placeholder("Choose or paste a folder");
        download.setEnabled(false);
        install.setEnabled(false);
        official.onChosen(() -> {
            clientCaption.setText("Game folder");
            clientDir.setText(DefaultDirs.minecraft().toString());
            showPage();
        });
        prism.onChosen(() -> {
            showPage();
            refreshPrismState();
        });
        exportFiles.onChosen(() -> {
            clientCaption.setText("Output folder");
            clientDir.setText(Path.of(System.getProperty("user.home", "."), "vellum-prism").toString());
            showPage();
        });
        prismSelect.onChange(i -> refreshPrismState());
        prismChoose.onClick(this::choosePrism);
        prismRestore.onClick(this::restorePrism);
        versions.onChange(i -> {
            if (!updating) {
                fillMinecraft();
            }
        });
        minecraft.onChange(i -> refreshChip());
        prereleases.onChange(b -> fillVersions());
        tabs.onChange(i -> {
            showPage();
            refreshChip();
        });
        eula.onChange(b -> {
            download.setEnabled(b);
            if (!b) {
                download.setChecked(false);
            }
        });
        eulaLink.onClick(() -> Links.open(ServerInstall.EULA_URL, this::note));
        theme.onClick(this::toggleTheme);
        install.onClick(this::start);
        browseClient.onClick(() -> browse(clientDir, browseClient));
        browseServer.onClick(() -> browse(serverDir, browseServer));
        official.choose();
        clientDir.setText(DefaultDirs.minecraft().toString());
        showPage();
        refreshThemeLabel();
    }

    private void note(String s) {
        log.add(s);
    }

    private void browse(Field field, Button opener) {
        browser.rememberFocus(opener);
        browser.open(FolderModel.nearestFolder(field.text()), p -> field.setText(p.toString()));
    }

    private void toggleTheme() {
        scene.setPalette(scene.target().dark ? Palette.LIGHT : Palette.DARK, true);
        refreshThemeLabel();
    }

    public void refreshThemeLabel() {
        theme.setText(scene.target().dark ? "Light theme" : "Dark theme");
    }

    private void showPage() {
        boolean client = tabs.selected() == 0;
        boolean patch = client && prism.isSelected();
        boolean folder = client && !patch;
        for (Widget w : List.of(official, prism, exportFiles)) {
            w.visible = client;
        }
        for (Widget w : List.of(clientCaption, clientDir, browseClient)) {
            w.visible = folder;
        }
        for (Widget w : List.of(prismCaption, prismSelect, prismChoose, prismStatus, prismRestore)) {
            w.visible = patch;
        }
        PrismLocator.Candidate sel = selectedPrism();
        boolean app = sel != null && sel.kind() == PrismLocator.Kind.APPIMAGE;
        prismReplace.visible = patch && app;
        prismNote.visible = patch && !app;
        for (Widget w : List.of(serverCaption, serverDir, browseServer, eula, eulaLink, download)) {
            w.visible = !client;
        }
        install.setText(patch ? "Patch Prism" : "Install");
        refreshInstallEnabled();
        scene.relayout();
        scene.invalidate();
    }

    private void refreshInstallEnabled() {
        boolean patch = tabs.selected() == 0 && prism.isSelected();
        boolean ok = !busy && catalog != null && !catalog.empty();
        if (patch) {
            PrismLocator.Candidate c = selectedPrism();
            ok &= c != null && c.usable() && !c.running();
        }
        install.setEnabled(ok);
    }

    public PrismLocator.Candidate selectedPrism() {
        int i = prismSelect.selected();
        return prismSelect.enabled() && i >= 0 && i < candidates.size() ? candidates.get(i) : null;
    }

    public List<PrismLocator.Candidate> prismCandidates() {
        return candidates;
    }

    public void refreshPrism() {
        worker.execute(() -> {
            List<PrismLocator.Candidate> found = PrismLocator.detect(env);
            scene.post(() -> setPrism(found, null));
        });
    }

    public void setPrism(List<PrismLocator.Candidate> found, java.nio.file.Path keep) {
        PrismLocator.Candidate old = keep == null ? selectedPrism() : null;
        Path want = keep != null ? keep : old == null ? null : old.program();
        candidates = new ArrayList<>(found);
        int sel = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (want != null && candidates.get(i).program().equals(want)) {
                sel = i;
            }
        }
        if (want == null) {
            for (int i = 0; i < candidates.size(); i++) {
                if (candidates.get(i).canPatch() || candidates.get(i).patched()) {
                    sel = i;
                    break;
                }
            }
        }
        List<String> labels = new ArrayList<>();
        for (PrismLocator.Candidate c : candidates) {
            labels.add(c.toString());
        }
        if (labels.isEmpty()) {
            labels.add("No Prism Launcher found");
        }
        prismSelect.setItems(labels, sel);
        prismSelect.setEnabled(!candidates.isEmpty());
        refreshPrismState();
    }

    private void refreshPrismState() {
        PrismLocator.Candidate c = selectedPrism();
        if (c == null) {
            prismStatus.setText("No Prism Launcher was found. Choose the folder that holds its program (prismlauncher).");
            prismStatus.tone(3);
            prismRestore.setEnabled(false);
        } else {
            prismStatus.setText(c.statusLine());
            prismStatus.tone(c.blocked() != null || c.status().state() == vellum.installer.PrismPatcher.State.UNSUPPORTED ? 2
                    : c.running() ? 3 : c.patched() ? 1 : 0);
            prismRestore.setEnabled(c.blocked() == null && !c.running() && java.nio.file.Files.isRegularFile(c.kind() == PrismLocator.Kind.APPIMAGE
                    ? vellum.installer.AppImageFlow.folderOf(c.program()).resolve(vellum.installer.AppImageFlow.RECORD) : vellum.installer.PrismPatcher.recordOf(c.program())));
        }
        PrismLocator.Candidate cur = selectedPrism();
        boolean isApp = cur != null && cur.kind() == PrismLocator.Kind.APPIMAGE;
        boolean patchMode = tabs.selected() == 0 && prism.isSelected();
        prismReplace.visible = patchMode && isApp;
        prismNote.visible = patchMode && !isApp;
        refreshInstallEnabled();
    }

    public void pollRunning() {
        if (busy || candidates.isEmpty()) {
            return;
        }
        List<PrismLocator.Candidate> snapshot = new ArrayList<>(candidates);
        worker.execute(() -> {
            List<PrismLocator.Candidate> now = PrismLocator.refreshRunning(env, snapshot);
            scene.post(() -> {
                boolean changed = now.size() != candidates.size();
                for (int i = 0; !changed && i < now.size(); i++) {
                    changed = now.get(i).running() != candidates.get(i).running();
                }
                if (changed && !busy) {
                    setPrism(now, selectedPrism() == null ? null : selectedPrism().program());
                }
            });
        });
    }

    private void choosePrism() {
        browser.rememberFocus(prismChoose);
        Path start = FolderModel.nearestFolder(selectedPrism() == null ? "" : selectedPrism().program().getParent().toString());
        browser.open(start, p -> {
            try {
                PrismLocator.Candidate c = PrismLocator.choose(env, p);
                List<PrismLocator.Candidate> list = new ArrayList<>(candidates);
                list.removeIf(x -> x.program().equals(c.program()));
                list.add(0, c);
                setPrism(list, c.program());
                log.add("Chosen Prism: " + c.program());
            } catch (java.io.IOException | RuntimeException e) {
                message.show(Message.Kind.ERROR, "That is not a Prism folder", String.valueOf(e.getMessage()));
            }
        });
    }

    private void restorePrism() {
        PrismLocator.Candidate c = selectedPrism();
        if (c == null || busy) {
            return;
        }
        message.hide();
        busy = true;
        refreshInstallEnabled();
        bar.reset();
        log.add("Restoring " + c.program() + "...");
        worker.execute(() -> {
            try {
                Report r = PrismFlow.restore(c);
                vellum.installer.GameEntry.remove(env, r);
                scene.post(() -> {
                    busy = false;
                    log.add(r.text());
                    message.show(Message.Kind.SUCCESS, "Restored the original Prism", r.summaryText());
                    refreshAfterPrism(c);
                });
            } catch (java.io.IOException | RuntimeException e) {
                scene.post(() -> {
                    busy = false;
                    log.add("Error: " + e.getMessage());
                    message.show(Message.Kind.ERROR, "Restore failed", String.valueOf(e.getMessage()));
                    refreshInstallEnabled();
                });
            }
        });
    }

    private void refreshAfterPrism(PrismLocator.Candidate c) {
        List<PrismLocator.Candidate> list = new ArrayList<>();
        for (PrismLocator.Candidate x : candidates) {
            list.add(x.program().equals(c.program()) ? PrismLocator.rebuild(env, x) : x);
        }
        setPrism(list, c.program());
    }

    public Catalog catalog() {
        return catalog;
    }

    public void setCatalog(Catalog c) {
        catalog = c;
        fillVersions();
        refreshInstallEnabled();
    }

    public void loadCatalog(Loader loader) {
        log.add("Reading the version list...");
        worker.execute(() -> {
            StringBuilder notes = new StringBuilder();
            try {
                Catalog c = loader.load(hosts, bundled, m -> notes.append(m).append('\n'));
                scene.post(() -> {
                    if (!notes.isEmpty()) {
                        log.add(notes.toString().strip());
                    }
                    setCatalog(c);
                    log.add(c.empty() ? "No versions are available." : "Ready.");
                });
            } catch (java.io.IOException | RuntimeException e) {
                scene.post(() -> {
                    log.add("Error: " + e.getMessage());
                    message.show(Message.Kind.ERROR, "No versions found", String.valueOf(e.getMessage()));
                });
            }
        });
    }

    private void fillVersions() {
        if (catalog == null) {
            return;
        }
        String keep = versions.selected() >= 0 && versions.selected() < picks.size() ? picks.get(versions.selected()).version() : null;
        picks = new ArrayList<>(catalog.picks(prereleases.checked()));
        List<String> labels = new ArrayList<>();
        int want = -1;
        Pick preferred = catalog.preferred(prereleases.checked());
        for (int i = 0; i < picks.size(); i++) {
            labels.add(picks.get(i).label());
            if (keep != null && picks.get(i).version().equals(keep)) {
                want = i;
            }
            if (want < 0 && preferred != null && picks.get(i).version().equals(preferred.version())) {
                want = -2 - i;
            }
        }
        if (want <= -2) {
            want = -2 - want;
        }
        updating = true;
        versions.setItems(labels, Math.max(0, want));
        updating = false;
        fillMinecraft();
    }

    private List<Pick> picks = new ArrayList<>();

    public Pick currentPick() {
        int i = versions.selected();
        return i >= 0 && i < picks.size() ? picks.get(i) : null;
    }

    private void fillMinecraft() {
        Pick p = currentPick();
        minecraft.setItems(p == null ? List.of() : p.minecraft(), 0);
        refreshChip();
    }

    private void refreshChip() {
        Pick p = currentPick();
        if (p == null) {
            chip.setText(" ");
            return;
        }
        String mc = minecraft.selectedText();
        chip.setText("Version " + p.version() + (mc.isEmpty() ? "" : " for Minecraft " + mc) + (tabs.selected() == 1 ? " (server)" : ""));
    }

    public boolean busy() {
        return busy;
    }

    public void start() {
        Pick pick = currentPick();
        String mc = minecraft.selectedText();
        if (pick == null || mc.isEmpty() || busy) {
            return;
        }
        boolean server = tabs.selected() == 1;
        boolean toPatch = !server && prism.isSelected();
        boolean toPrism = !server && exportFiles.isSelected();
        if (toPatch) {
            startPatch(pick, mc);
            return;
        }
        String dirText = (server ? serverDir : clientDir).text().strip();
        message.hide();
        if (dirText.isEmpty()) {
            message.show(Message.Kind.ERROR, "Choose a folder", "Pick a folder first, then press Install.");
            return;
        }
        Path dir;
        try {
            dir = Path.of(dirText);
        } catch (RuntimeException e) {
            message.show(Message.Kind.ERROR, "That folder is not valid", String.valueOf(e.getMessage()));
            return;
        }
        boolean accept = eula.checked();
        boolean fetchServer = server && accept && download.checked() && !ServerInstall.hasOfficialJar(dir);
        busy = true;
        install.setEnabled(false);
        bar.reset();
        bar.setBusy(true);
        bar.set(0.02f, "Starting");
        log.add("Installing Vellum " + pick.version() + " for Minecraft " + mc + "...");
        Path target = dir;
        worker.execute(() -> {
            try {
                Progress progress = (m, f) -> scene.post(() -> bar.set((float) f, m));
                Report r = server ? ServerInstall.install(hosts, AGENT, pick, mc, target, fetchServer, accept, progress)
                        : toPrism ? PrismExport.export(hosts, AGENT, pick, mc, target, progress)
                        : OfficialInstall.install(hosts, AGENT, pick, mc, target, progress);
                if (!server && !toPrism) {
                    vellum.installer.GameEntry.install(env, r);
                }
                scene.post(() -> finished(pick, mc, r, null));
            } catch (java.io.IOException | RuntimeException e) {
                scene.post(() -> finished(pick, mc, null, e));
            }
        });
    }

    private void startPatch(Pick pick, String mc) {
        PrismLocator.Candidate c = selectedPrism();
        message.hide();
        if (c == null) {
            message.show(Message.Kind.ERROR, "No Prism chosen", "Choose a Prism program first.");
            return;
        }
        busy = true;
        install.setEnabled(false);
        bar.reset();
        bar.setBusy(true);
        bar.set(0.02f, "Starting");
        boolean replace = prismReplace.visible && prismReplace.checked();
        log.add("Patching " + c.program() + " for Vellum " + pick.version() + "...");
        worker.execute(() -> {
            try {
                Progress progress = (m, f) -> scene.post(() -> bar.set((float) f, m));
                Report r = PrismFlow.patch(hosts, AGENT, c, pick, env, new PrismFlow.Options(replace, false), progress);
                scene.post(() -> {
                    finished(pick, mc, r, null, "Patched Prism for Vellum " + pick.version());
                    refreshAfterPrism(c);
                });
            } catch (java.io.IOException | RuntimeException e) {
                scene.post(() -> finished(pick, mc, null, e, "Patching Prism failed"));
            }
        });
    }

    private void finished(Pick pick, String mc, Report r, Exception e) {
        finished(pick, mc, r, e, e == null ? "Installed Vellum " + pick.version() + " for Minecraft " + mc : "The install failed");
    }

    private void finished(Pick pick, String mc, Report r, Exception e, String heading) {
        busy = false;
        bar.setBusy(false);
        refreshInstallEnabled();
        if (e == null) {
            bar.set(1f, "Done");
            log.add(r.text());
            message.show(Message.Kind.SUCCESS, heading, r.summaryText());
        } else {
            bar.set(bar.value(), "Failed");
            log.add("Error: " + e.getMessage());
            message.show(Message.Kind.ERROR, heading, String.valueOf(e.getMessage()));
        }
    }

    @Override
    public void layout(Scene s, float W, float H) {
        float cw = Math.min(W - 48f, MAX_COLUMN);
        float x0 = (W - cw) / 2f;
        logo.bounds(x0, 18, 56, 56);
        float tw = 124f;
        theme.bounds(x0 + cw - tw, 26, tw, 36);
        title.bounds(x0 + 72, 14, cw - 72 - tw - 12, 40);
        chip.bounds(x0 + 74, 54, cw - 72 - tw - 12, 20);

        float cy = 92f;
        float pad = 22f;
        float xi = x0 + pad;
        float iw = cw - pad * 2;
        float ch = tabs.selected() == 1 ? 268f : prism.isSelected() ? 320f : 236f;
        card.bounds(x0, cy, cw, ch);
        float vw = iw * 0.46f;
        float mw = iw * 0.17f;
        capVersion.bounds(xi, cy + 16, vw, 16);
        capMc.bounds(xi + vw + 16, cy + 16, mw, 16);
        versions.bounds(xi, cy + 34, vw, 40);
        minecraft.bounds(xi + vw + 16, cy + 34, mw, 40);
        float px = xi + vw + 16 + mw + 20;
        prereleases.bounds(px, cy + 34, Math.max(prereleases.preferredWidth(), xi + iw - px), 40);
        tabs.bounds(xi, cy + 88, 236, 38);
        float py = cy + 140;
        float capw = 100f;
        float bw = 92f;
        float rx = xi;
        for (Radio r : List.of(official, prism, exportFiles)) {
            r.bounds(rx, py, r.preferredWidth(), 28);
            rx += r.preferredWidth() + 26;
        }
        float chooseW = 140f;
        prismCaption.bounds(xi, py + 38, capw, 38);
        prismSelect.bounds(xi + capw + 4, py + 38, iw - capw - 4 - chooseW - 12, 38);
        prismChoose.bounds(xi + iw - chooseW, py + 38, chooseW, 38);
        prismStatus.bounds(xi, py + 86, iw, 34);
        prismRestore.bounds(xi, py + 128, 150, 36);
        prismNote.bounds(xi + 164, py + 128, iw - 164, 36);
        prismReplace.bounds(xi + 164, py + 128, Math.min(prismReplace.preferredWidth(), iw - 164), 36);
        clientCaption.bounds(xi, py + 38, capw, 38);
        clientDir.bounds(xi + capw + 4, py + 38, iw - capw - 4 - bw - 12, 38);
        browseClient.bounds(xi + iw - bw, py + 38, bw, 38);
        serverCaption.bounds(xi, py, capw, 38);
        serverDir.bounds(xi + capw + 4, py, iw - capw - 4 - bw - 12, 38);
        browseServer.bounds(xi + iw - bw, py, bw, 38);
        eula.bounds(xi, py + 48, eula.preferredWidth(), 28);
        eulaLink.bounds(xi + eula.preferredWidth() + 10, py + 49, eulaLink.preferredWidth(), 26);
        download.bounds(xi, py + 80, download.preferredWidth(), 28);

        float ay = cy + ch + 16f;
        float iwid = Math.max(150f, install.preferredWidth());
        install.bounds(x0, ay, iwid, 44);
        bar.bounds(x0 + iwid + 16, ay + 8, cw - iwid - 16, 28);
        float ry = ay + 44 + 14;
        float avail = Math.max(60f, H - 20f - ry);
        if (message.visible) {
            float mh = Math.min(message.preferredHeight(cw), Math.max(56f, avail - 60f));
            message.bounds(x0, ry, cw, mh);
            float lh = avail - mh - 10;
            log.visible = lh >= 40f;
            log.bounds(x0, ry + mh + 10, cw, Math.max(0f, lh));
        } else {
            message.bounds(x0, ry, cw, 0);
            log.visible = true;
            log.bounds(x0, ry, cw, avail);
        }
        float bwid = Math.min(580f, W - 48f);
        float bh = Math.min(460f, H - 48f);
        browser.bounds((W - bwid) / 2f, (H - bh) / 2f, bwid, bh);
    }

    public Scene scene() {
        return scene;
    }
}
