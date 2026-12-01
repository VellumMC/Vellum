package vellum.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.ModList;

public final class ModsScreen extends Screen {
    static final int TOP = 58;

    final Screen parent;
    List<ModContainer> all = List.of();
    ModContainer selected;
    PickList<ModContainer> list;
    EditBox search;
    Button settings;
    int listWidth;
    String filter = "";

    public ModsScreen(Screen parent) {
        super(Component.literal("Mods"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        all = ModList.installed(FabricLoader.getInstance().getAllMods());
        listWidth = Math.max(150, Math.min(260, width * 9 / 20));
        search = new EditBox(font, 8, 32, listWidth, 18, Component.literal("Search mods"));
        search.setHint(Component.literal("Search installed mods"));
        search.setMaxLength(48);
        search.setValue(filter);
        search.setResponder(text -> {
            filter = text;
            fill();
        });
        addRenderableWidget(search);
        list = new PickList<>(listWidth, height - TOP - 36, TOP, 38, this::select);
        list.setX(8);
        addRenderableWidget(list);
        int buttons = Math.min(110, (width - 32) / 4);
        int left = (width - buttons * 4 - 12) / 2;
        settings = addRenderableWidget(Button.builder(Component.literal("Settings"), b -> openSettings())
                .bounds(left, height - 24, buttons, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Find mods"), b -> Minecraft.getInstance().setScreenAndShow(
                new ModBrowserScreen(this, PackEditScreen.modsFolder(), "your mods folder"))).bounds(left + buttons + 4, height - 24, buttons, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Open mods folder"), b -> ProblemScreen.openFolder())
                .bounds(left + (buttons + 4) * 2, height - 24, buttons, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + (buttons + 4) * 3, height - 24, buttons, 20).build());
        ModContainer keep = selected;
        fill();
        if (keep != null) {
            list.select(keep);
        }
        if (list.picked() == null && !list.children().isEmpty()) {
            list.setSelected(list.children().get(0));
        }
    }

    void fill() {
        String f = filter.strip().toLowerCase(Locale.ROOT);
        List<ModContainer> shown = all.stream().filter(m -> f.isEmpty() || m.getMetadata().getName().toLowerCase(Locale.ROOT).contains(f)
                || m.getMetadata().getId().toLowerCase(Locale.ROOT).contains(f)).toList();
        list.fill(shown, m -> m.getMetadata().getName(), m -> m.getMetadata().getVersion().getFriendlyString(), IconStore::mod);
    }

    void select(ModContainer mod) {
        selected = mod;
        if (settings != null) {
            settings.active = mod != null && ModConfigs.of(mod.getMetadata().getId()) != null;
        }
    }

    void openSettings() {
        ConfigScreenFactory<?> factory = selected == null ? null : ModConfigs.of(selected.getMetadata().getId());
        if (factory == null) {
            return;
        }
        try {
            Screen screen = factory.create(this);
            if (screen != null) {
                Minecraft.getInstance().setScreenAndShow(screen);
            } else {
                settings.active = false;
            }
        } catch (Throwable t) {
            System.err.println("  settings screen of " + selected.getMetadata().getId() + " failed: " + t);
            settings.active = false;
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        Style.bar(g, width, 0, 24, true);
        IconStore.draw(g, IconStore.logo(), 8, 4, 16);
        g.text(font, "Mods", 30, 8, Style.WHITE);
        Style.chip(g, all.size() + " installed", 30 + font.width("Mods") + 8, 6, Style.GOLD);
        Style.bar(g, width, height - 30, height, false);
        int x = listWidth + 16;
        int bottom = height - 36;
        Style.card(g, x, 32, width - 8, bottom);
        if (selected == null) {
            g.text(font, all.isEmpty() ? "No mods installed" : "No mod matches that search", x + 10, 44, Style.GREY);
            return;
        }
        ModMetadata m = selected.getMetadata();
        int room = width - 8 - x - 20;
        g.enableScissor(x + 1, 33, width - 9, bottom - 1);
        IconStore.draw(g, IconStore.mod(selected), x + 10, 42, 48);
        g.text(font, PickList.Row.fit(m.getName(), room - 58), x + 68, 46, Style.WHITE);
        g.text(font, PickList.Row.fit(m.getVersion().getFriendlyString() + "   " + m.getId(), room - 58), x + 68, 58, Style.GREY);
        int cx = x + 68;
        switch (m.getEnvironment()) {
            case CLIENT -> cx = Style.chip(g, "Client", cx, 70, Style.EDGE);
            case SERVER -> cx = Style.chip(g, "Server", cx, 70, Style.EDGE);
            default -> {
            }
        }
        if (!m.getLicense().isEmpty()) {
            cx = Style.chip(g, String.join(", ", m.getLicense()), cx, 70, Style.GOLD);
        }
        int bundled = selected.getContainedMods().size();
        if (bundled > 0) {
            Style.chip(g, bundled + (bundled == 1 ? " bundled mod" : " bundled mods"), cx, 70, Style.GREY);
        }
        int y = 96;
        String authors = m.getAuthors().stream().map(p -> p.getName()).collect(Collectors.joining(", "));
        if (!authors.isEmpty()) {
            g.text(font, "By", x + 10, y, Style.GREY);
            y = line(g, authors, x + 24, y, room - 14, 0xFFE0DBF2);
        }
        line(g, m.getDescription(), x + 10, y + 6, room, Style.WHITE);
        g.disableScissor();
    }

    int line(GuiGraphicsExtractor g, String text, int x, int y, int room, int color) {
        if (text.isEmpty()) {
            return y;
        }
        Component c = Component.literal(text);
        g.textWithWordWrap(font, c, x, y, room, color);
        return y + font.wordWrapHeight(c, room) + 3;
    }
}
