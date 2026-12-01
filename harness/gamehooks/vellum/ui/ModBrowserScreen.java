package vellum.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

/** Browses Modrinth's Fabric mods by popularity, newest or category, with search on top, and installs one into a mods folder. */
public final class ModBrowserScreen extends Screen {
    static final int TOP = 58;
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
    final Modrinth api = new Modrinth(Modrinth.DEFAULT_BASE, "0.0.0");
    final AtomicBoolean cancel = new AtomicBoolean();
    final List<Modrinth.Hit> loaded = new ArrayList<>();
    volatile String status = "";
    volatile boolean busy;
    volatile long total;
    int sort;
    int category;
    String shownQuery = "";
    boolean started;
    PickList<Modrinth.Hit> results;
    EditBox query;
    Button sortButton;
    Button categoryButton;
    Button install;
    Button more;
    Modrinth.Hit chosen;
    int listWidth;

    public ModBrowserScreen(Screen parent, Path dest, String where) {
        super(Component.literal("Find mods"));
        this.parent = parent;
        this.dest = dest;
        this.where = where;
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
        listWidth = Math.max(150, Math.min(260, width * 9 / 20));
        int button = Math.min(128, (width - 120) / 2);
        query = new EditBox(font, 8, 32, width - 24 - button * 2, 18, Component.literal("Search Modrinth"));
        query.setHint(Component.literal("Search all Fabric mods"));
        query.setMaxLength(64);
        query.setValue(shownQuery);
        addRenderableWidget(query);
        sortButton = addRenderableWidget(Button.builder(Component.literal("Sort: " + SORTS.get(sort).label()), b -> {
            sort = (sort + 1) % SORTS.size();
            reload();
        }).bounds(width - 12 - button * 2, 31, button, 20).build());
        categoryButton = addRenderableWidget(Button.builder(Component.literal("Type: " + pretty(CATEGORIES.get(category))), b -> {
            category = (category + 1) % CATEGORIES.size();
            reload();
        }).bounds(width - 8 - button, 31, button, 20).build());
        results = new PickList<>(listWidth, height - TOP - 50, TOP, 38, hit -> {
            chosen = hit;
            if (install != null) {
                install.active = hit != null && !busy;
            }
        });
        results.setX(8);
        addRenderableWidget(results);
        more = addRenderableWidget(Button.builder(Component.literal("Load more"), b -> load(true)).bounds(width / 2 - 214, height - 24, 100, 20).build());
        install = addRenderableWidget(Button.builder(Component.literal("Install"), b -> install()).bounds(width / 2 - 110, height - 24, 106, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 + 4, height - 24, 106, 20).build());
        install.active = false;
        more.active = false;
        if (!started) {
            started = true;
            load(false);
        } else {
            show(false);
        }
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

    void install() {
        Modrinth.Hit hit = chosen;
        if (hit == null || busy) {
            return;
        }
        busy = true;
        install.active = false;
        status = "Installing " + hit.title() + "...";
        Background.run("vellum-modrinth-install", () -> {
            try {
                ModInstall.Done done = ModInstall.install(api, hit.projectId(), minecraft(), dest,
                        id -> FabricLoader.getInstance().isModLoaded(id), (m, f) -> status = m, cancel);
                status = "Installed " + String.join(", ", done.files()) + " in " + where + ". "
                        + (done.skipped().isEmpty() ? "" : "Could not add: " + String.join("; ", done.skipped()) + ". ")
                        + "Reload mods to use it.";
            } catch (Exception e) {
                status = "Install failed: " + e.getMessage();
            } finally {
                busy = false;
                install.active = chosen != null;
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Style.bar(g, width, 0, 24, true);
        IconStore.draw(g, IconStore.logo(), 8, 4, 16);
        g.text(font, "Find mods", 30, 8, Style.WHITE);
        g.text(font, "Fabric, Minecraft " + minecraft() + ", into " + where, 30 + font.width("Find mods") + 10, 8, Style.GREY);
        Style.bar(g, width, height - 30, height, false);
        int x = listWidth + 16;
        int bottom = height - 48;
        Style.card(g, x, TOP, width - 8, bottom);
        if (chosen != null) {
            IconStore.Icon icon = IconStore.remote(chosen.iconUrl());
            if (icon != null) {
                IconStore.draw(g, icon, x + 10, TOP + 10, 48);
            } else {
                g.fill(x + 10, TOP + 10, x + 58, TOP + 58, Style.DEEP);
            }
            int room = width - 8 - x - 76;
            g.text(font, Row.fit(chosen.title(), room), x + 68, TOP + 12, Style.WHITE);
            g.text(font, Row.fit("By " + chosen.author(), room), x + 68, TOP + 24, Style.GREY);
            int cx = x + 68;
            int cy = TOP + 38;
            g.text(font, Style.count(chosen.downloads()) + " downloads", cx, cy, Style.GOLD);
            int chipX = x + 10;
            int chipY = TOP + 64;
            for (String c : chosen.categories()) {
                if (CATEGORIES.contains(c) && chipX + font.width(pretty(c)) + 12 < width - 12) {
                    chipX = Style.chip(g, pretty(c), chipX, chipY, Style.EDGE);
                }
            }
            g.enableScissor(x + 1, TOP + 82, width - 9, bottom - 1);
            g.textWithWordWrap(font, Component.literal(chosen.description()), x + 10, TOP + 84, width - 8 - x - 20, 0xFFE0DBF2);
            g.disableScissor();
        } else {
            g.textWithWordWrap(font, Component.literal(loaded.isEmpty() ? status : "Pick a mod from the list."), x + 10, TOP + 10, width - 8 - x - 20, Style.GREY);
        }
        g.text(font, Row.fit(status, width - 16), 8, height - 42, Style.GREY);
    }

    private static final class Row {
        static String fit(String s, int room) {
            return PickList.Row.fit(s, room);
        }
    }
}
