package vellum.ui;

import java.nio.file.Path;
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

/** Searches Modrinth for Fabric mods and downloads one, with what it requires, into a mods folder. */
public final class ModBrowserScreen extends Screen {
    static final int TOP = 54;

    final Screen parent;
    final Path dest;
    final String where;
    final Modrinth api = new Modrinth(Modrinth.DEFAULT_BASE, "0.0.0");
    final AtomicBoolean cancel = new AtomicBoolean();
    volatile String status = "Type a name and press Search.";
    volatile boolean busy;
    PickList<Modrinth.Hit> results;
    EditBox query;
    Button install;
    Modrinth.Hit chosen;
    int listWidth;

    public ModBrowserScreen(Screen parent, Path dest, String where) {
        super(Component.literal("Find mods"));
        this.parent = parent;
        this.dest = dest;
        this.where = where;
    }

    @Override
    protected void init() {
        listWidth = Math.max(140, Math.min(240, width * 9 / 20));
        query = new EditBox(font, 8, 28, width - 104, 18, Component.literal("Search Modrinth"));
        query.setHint(Component.literal("Search Modrinth"));
        query.setMaxLength(64);
        addRenderableWidget(query);
        setInitialFocus(query);
        addRenderableWidget(Button.builder(Component.literal("Search"), b -> search()).bounds(width - 92, 27, 84, 20).build());
        results = new PickList<>(listWidth, height - TOP - 62, TOP, hit -> {
            chosen = hit;
            if (install != null) {
                install.active = hit != null && !busy;
            }
        });
        results.setX(8);
        addRenderableWidget(results);
        install = addRenderableWidget(Button.builder(Component.literal("Install"), b -> install()).bounds(width / 2 - 154, height - 28, 150, 20).build());
        install.active = false;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 + 4, height - 28, 150, 20).build());
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (query != null && query.isFocused() && event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN) {
            search();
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

    void search() {
        if (busy) {
            return;
        }
        String text = query.getValue();
        busy = true;
        status = "Searching...";
        Background.run("vellum-modrinth-search", () -> {
            try {
                Modrinth.SearchResult r = api.search(text, "fabric", minecraft(), "mod", 40, 0);
                Minecraft.getInstance().execute(() -> {
                    results.fill(r.hits(), Modrinth.Hit::title, h -> h.author() + "  " + h.downloads() + " downloads");
                    status = r.hits().isEmpty() ? "Nothing found for Minecraft " + minecraft() + "." : r.total() + " found.";
                });
            } catch (Exception e) {
                status = "Search failed: " + e.getMessage();
            } finally {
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
        g.centeredText(font, "Find mods (Fabric, Minecraft " + minecraft() + ")", width / 2, 12, 0xFFFFFFFF);
        int x = listWidth + 20;
        int room = width - x - 8;
        if (chosen != null) {
            g.text(font, chosen.title(), x, TOP + 4, 0xFFFFFFFF);
            g.text(font, "By " + chosen.author() + ", " + chosen.downloads() + " downloads", x, TOP + 16, 0xFFA0A0A0);
            g.textWithWordWrap(font, Component.literal(chosen.description()), x, TOP + 32, room, 0xFFD0D0D0);
        }
        Component s = Component.literal(status);
        g.textWithWordWrap(font, s, 8, height - 28 - font.wordWrapHeight(s, width - 16) - 4, width - 16, 0xFFA0A0A0);
    }
}
