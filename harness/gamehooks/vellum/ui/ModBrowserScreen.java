package vellum.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.pack.ModInstall;
import vellum.pack.Modrinth;

/** Browses Modrinth's Fabric mods by popularity, newest or category, with search on top and an Install button on every row. */
public final class ModBrowserScreen extends Screen {
    static final int PAGE = 30;

    record Sort(String label, String index) {
    }

    static final List<Sort> SORTS = List.of(new Sort("Most downloaded", "downloads"), new Sort("Best match", "relevance"),
            new Sort("Most followed", "follows"), new Sort("Newest", "newest"), new Sort("Recently updated", "updated"));
    static final List<String> CATEGORIES = List.of("", "adventure", "decoration", "equipment", "food", "game-mechanics", "magic", "management",
            "mobs", "optimization", "social", "storage", "technology", "transportation", "utility", "worldgen");

    final Screen parent;
    final Path dest;
    final String where;
    final boolean tabbed;
    final Modrinth api = new Modrinth(Modrinth.DEFAULT_BASE, "0.0.0");
    final AtomicBoolean cancel = new AtomicBoolean();
    final List<Modrinth.Hit> loaded = new ArrayList<>();
    final Set<String> added = new HashSet<>();
    volatile String status = "";
    volatile boolean busy;
    volatile String working = "";
    volatile Set<String> known = Set.of();
    boolean checked;
    volatile long total;
    int sort;
    int category;
    String shownQuery = "";
    boolean started;
    PickList<Modrinth.Hit> results;
    EditBox query;
    Button sortButton;
    Button categoryButton;
    Button more;
    int top;

    public ModBrowserScreen(Screen parent, Path dest, String where) {
        this(parent, dest, where, false);
    }

    public ModBrowserScreen(Screen parent, Path dest, String where, boolean tabbed) {
        super(Component.literal("Find mods"));
        this.parent = parent;
        this.dest = dest;
        this.where = where;
        this.tabbed = tabbed;
    }

    static String pretty(String category) {
        if (category.isEmpty()) {
            return "All";
        }
        String s = category.replace('-', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @Override
    protected void init() {
        top = tabbed ? TabBar.HEIGHT + 6 : 32;
        if (tabbed) {
            addRenderableWidget(new TabBar(parent, 1, width));
        }
        int sortW = Math.min(150, width / 3);
        int typeW = Math.min(110, width / 4);
        query = new EditBox(font, 8, top, width - 24 - sortW - typeW, 16, Component.literal("Search Modrinth"));
        query.setHint(Component.literal("Search all Fabric mods"));
        query.setMaxLength(64);
        query.setValue(shownQuery);
        addRenderableWidget(query);
        sortButton = addRenderableWidget(Button.builder(Component.literal("Sort: " + SORTS.get(sort).label()), b -> {
            sort = (sort + 1) % SORTS.size();
            reload();
        }).bounds(width - 12 - sortW - typeW, top - 1, sortW, 18).build());
        categoryButton = addRenderableWidget(Button.builder(Component.literal("Type: " + pretty(CATEGORIES.get(category))), b -> {
            category = (category + 1) % CATEGORIES.size();
            reload();
        }).bounds(width - 8 - typeW, top - 1, typeW, 18).build());
        results = new PickList<>(width - 16, height - top - 22 - 34, top + 22, 30, hit -> {
        });
        results.columns(h -> h.description(), h -> label(h), h -> !installed(h), this::install);
        results.viewButton("View page", this::viewPage);
        results.setX(8);
        addRenderableWidget(results);
        more = addRenderableWidget(Button.builder(Component.literal("Load more"), b -> load(true)).bounds(width / 2 - 62, height - 25, 60, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 + 2, height - 25, 60, 20).build());
        more.active = false;
        setInitialFocus(query);
        if (!checked) {
            checked = true;
            identifyInstalled();
        }
        if (!started) {
            started = true;
            load(false);
        } else {
            show(false);
        }
    }

    static String plain(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Asks Modrinth which projects the jars in the target folder are, so installed mods are not offered again. */
    void identifyInstalled() {
        Background.run("vellum-installed", () -> {
            try {
                List<String> hashes = new ArrayList<>();
                if (java.nio.file.Files.isDirectory(dest)) {
                    try (var s = java.nio.file.Files.list(dest)) {
                        for (Path p : s.filter(p -> p.toString().endsWith(".jar")).toList()) {
                            var md = java.security.MessageDigest.getInstance("SHA-1");
                            try (var in = java.nio.file.Files.newInputStream(p)) {
                                byte[] buf = new byte[1 << 16];
                                for (int n; (n = in.read(buf)) > 0; ) {
                                    md.update(buf, 0, n);
                                }
                            }
                            hashes.add(java.util.HexFormat.of().formatHex(md.digest()));
                        }
                    }
                }
                known = api.projectsOf(hashes);
            } catch (Exception e) {
                known = Set.of();
            }
        });
    }

    boolean forGame() {
        return tabbed || dest.toAbsolutePath().normalize().equals(PackEditScreen.modsFolder().toAbsolutePath().normalize());
    }

    boolean installed(Modrinth.Hit h) {
        if (added.contains(h.projectId()) || known.contains(h.projectId())) {
            return true;
        }
        if (!forGame()) {
            return false;
        }
        FabricLoader loader = FabricLoader.getInstance();
        String title = plain(h.title());
        return loader.isModLoaded(h.slug()) || loader.isModLoaded(h.slug().replace('-', '_'))
                || loader.getAllMods().stream().anyMatch(m -> plain(m.getMetadata().getName()).equals(title) || plain(m.getMetadata().getId()).equals(plain(h.slug())));
    }

    String label(Modrinth.Hit h) {
        return h.projectId().equals(working) ? "..." : installed(h) ? "Installed" : "Install";
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (query != null && query.isFocused() && event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN) {
            shownQuery = query.getValue();
            if (!shownQuery.isBlank() && sort == 0) {
                sort = 1;
                sortButton.setMessage(Component.literal("Sort: " + SORTS.get(sort).label()));
            }
            reload();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        cancel.set(true);
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    String minecraft() {
        return SharedConstants.getCurrentVersion().name();
    }

    void reload() {
        sortButton.setMessage(Component.literal("Sort: " + SORTS.get(sort).label()));
        categoryButton.setMessage(Component.literal("Type: " + pretty(CATEGORIES.get(category))));
        loaded.clear();
        total = 0;
        show(false);
        load(false);
    }

    void show(boolean keepPlace) {
        results.fill(loaded, Modrinth.Hit::title, h -> Style.count(h.downloads()) + " downloads  " + h.author(),
                h -> IconStore.remote(h.iconUrl()), keepPlace);
        more.active = !busy && loaded.size() < total;
    }

    void load(boolean append) {
        if (busy) {
            return;
        }
        busy = true;
        more.active = false;
        status = "Loading...";
        String text = shownQuery.strip();
        String index = SORTS.get(sort).index();
        List<String> cats = CATEGORIES.get(category).isEmpty() ? List.of() : List.of(CATEGORIES.get(category));
        int offset = append ? loaded.size() : 0;
        Background.run("vellum-modrinth-search", () -> {
            try {
                Modrinth.SearchResult r = api.search(text, "fabric", minecraft(), "mod", cats, index, PAGE, offset);
                Minecraft.getInstance().execute(() -> {
                    loaded.addAll(r.hits());
                    total = r.total();
                    busy = false;
                    show(append);
                    status = loaded.isEmpty() ? "Nothing found for Minecraft " + minecraft() + "." : loaded.size() + " of " + r.total() + " mods";
                });
            } catch (Exception e) {
                status = "Could not load mods: " + e.getMessage();
                busy = false;
            }
        });
    }

    /** Opens the project on Modrinth, after the game's own "open this link?" question. */
    void viewPage(Modrinth.Hit hit) {
        String slug = hit.slug().isEmpty() ? hit.projectId() : hit.slug();
        if (!slug.matches("[A-Za-z0-9._-]{1,64}")) {
            status = "This mod has no page to open.";
            return;
        }
        net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create("https://modrinth.com/mod/" + slug));
    }

    /** Asks whether to reload the mods now, unless the player turned that question off in the settings. */
    void offerReload() {
        boolean active = forGame() || (dest.getParent() != null && vellum.auto.Packs.isActiveId(dest.getParent().getFileName().toString()));
        if (!Boolean.getBoolean("vellum.session") || !active || !vellum.auto.AutoConfig.flag(vellum.autoinstall.ClientBridge.FILE, "ui.ask-reload", true)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new net.minecraft.client.gui.screens.ConfirmScreen(yes -> {
            mc.setScreenAndShow(this);
            if (yes) {
                String problem = vellum.auto.ReloadRequest.check(null);
                if (problem == null) {
                    vellum.auto.ReloadRequest.request(vellum.auto.ReloadRequest.menu());
                } else {
                    mc.setScreenAndShow(new ProblemScreen(this, problem));
                }
            }
        }, Component.literal("Reload your mods?"), Component.literal("The new mod is only used after the game reloads its mods. "
                + "Your world or server is rejoined afterwards. You can turn this question off in the Vellum settings."),
                Component.literal("Reload now"), Component.literal("Not now")));
    }

    void install(Modrinth.Hit hit) {
        if (busy || installed(hit)) {
            return;
        }
        busy = true;
        working = hit.projectId();
        status = "Installing " + hit.title() + "...";
        Background.run("vellum-modrinth-install", () -> {
            try {
                ModInstall.Done done = ModInstall.install(api, hit.projectId(), minecraft(), dest,
                        id -> FabricLoader.getInstance().isModLoaded(id), (m, f) -> status = m, cancel);
                added.add(hit.projectId());
                Minecraft.getInstance().execute(this::offerReload);
                status = "Installed " + String.join(", ", done.files()) + " in " + where + ". "
                        + (done.skipped().isEmpty() ? "" : "Could not add: " + String.join("; ", done.skipped()) + ". ")
                        + "Reload mods to use it.";
            } catch (Exception e) {
                status = "Install failed: " + e.getMessage();
            } finally {
                busy = false;
                working = "";
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        if (!tabbed) {
            g.fill(0, 0, width, 24, Style.BODY);
            g.fill(0, 23, width, 24, Style.EDGE);
            IconStore.draw(g, IconStore.logo(), 8, 4, 16);
            g.text(font, "Find mods", 30, 8, Style.WHITE);
            g.text(font, "Fabric, Minecraft " + minecraft() + ", into " + where, 30 + font.width("Find mods") + 10, 8, Style.GREY);
        }
        g.fill(0, height - 30, width, height, Style.BODY);
        g.fill(0, height - 30, width, height - 29, Style.EDGE);
        String s = PickList.Row.fit(status, width / 2 - 80);
        g.text(font, s, 8, height - 19, Style.GREY);
        if (tabbed) {
            String right = "Fabric  Minecraft " + minecraft() + "  into " + where;
            right = PickList.Row.fit(right, width / 2 - 80);
            g.text(font, right, width - 8 - font.width(right), height - 19, Style.GREY);
        }
    }
}
