package vellum.ui;

import com.mojang.blaze3d.Blaze3D;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.ModList;

public final class ModsScreen extends Screen {
    static final int TOP = 32;
    static final int ROW = 30;

    final Screen parent;
    List<ModContainer> mods = List.of();
    ModContainer selected;
    Button settings;
    int listWidth;

    public ModsScreen(Screen parent) {
        super(Component.literal("Mods"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        mods = ModList.installed(FabricLoader.getInstance().getAllMods());
        listWidth = Math.max(120, Math.min(200, width * 2 / 5));
        Entries list = new Entries(height - TOP - 36);
        list.setX(8);
        addRenderableWidget(list);
        for (ModContainer m : mods) {
            list.add(new ModRow(m));
        }
        int buttons = Math.min(120, (width - 32) / 3);
        int left = (width - buttons * 3 - 8) / 2;
        settings = addRenderableWidget(Button.builder(Component.literal("Settings"), b -> openSettings())
                .bounds(left, height - 28, buttons, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Open mods folder"), b -> openFolder())
                .bounds(left + buttons + 4, height - 28, buttons, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(left + (buttons + 4) * 2, height - 28, buttons, 20).build());
        ModContainer keep = selected;
        select(null);
        for (ModRow e : list.children()) {
            if (keep == null || e.mod == keep) {
                list.setSelected(e);
                break;
            }
        }
    }

    void select(ModContainer mod) {
        selected = mod;
        settings.active = mod != null && ModConfigs.of(mod.getMetadata().getId()) != null;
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

    void openFolder() {
        Path dir = Path.of(System.getProperty("vellum.mods", "mods"));
        try {
            Files.createDirectories(dir);
            Blaze3D.openPath(dir);
        } catch (Exception e) {
            System.err.println("  could not open " + dir + ": " + e);
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, "Mods (" + mods.size() + ")", width / 2, 12, 0xFFFFFFFF);
        int x = listWidth + 20;
        int room = width - x - 8;
        if (selected == null) {
            g.text(font, "No mods installed", x, TOP + 8, 0xFFA0A0A0);
            return;
        }
        ModMetadata m = selected.getMetadata();
        g.enableScissor(x, TOP, width - 4, height - 36);
        IconStore.draw(g, IconStore.mod(selected), x, TOP + 4, 32);
        g.text(font, m.getName(), x + 40, TOP + 8, 0xFFFFFFFF);
        g.text(font, m.getVersion().getFriendlyString() + "  " + m.getId(), x + 40, TOP + 22, 0xFFA0A0A0);
        int y = TOP + 44;
        String authors = m.getAuthors().stream().map(p -> p.getName()).collect(Collectors.joining(", "));
        y = line(g, authors.isEmpty() ? "" : "By " + authors, x, y, room, 0xFFD0D0D0);
        y = line(g, m.getLicense().isEmpty() ? "" : "License: " + String.join(", ", m.getLicense()), x, y, room, 0xFFA0A0A0);
        int bundled = selected.getContainedMods().size();
        y = line(g, bundled == 0 ? "" : "Includes " + bundled + (bundled == 1 ? " bundled mod" : " bundled mods"), x, y, room, 0xFFA0A0A0);
        line(g, m.getDescription(), x, y + 4, room, 0xFFFFFFFF);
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

    final class Entries extends ObjectSelectionList<ModRow> {
        Entries(int height) {
            super(Minecraft.getInstance(), ModsScreen.this.listWidth, height, TOP, ROW);
        }

        void add(ModRow e) {
            addEntry(e);
        }

        @Override
        public int getRowWidth() {
            return getWidth() - 14;
        }

        @Override
        protected int scrollBarX() {
            return getRight() - 6;
        }

        @Override
        public void setSelected(ModRow e) {
            super.setSelected(e);
            if (e != null) {
                select(e.mod);
            }
        }
    }

    final class ModRow extends ObjectSelectionList.Entry<ModRow> {
        final ModContainer mod;

        ModRow(ModContainer mod) {
            this.mod = mod;
        }

        @Override
        public Component getNarration() {
            return Component.literal(mod.getMetadata().getName());
        }

        @Override
        public void extractContent(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta) {
            int x = getContentX();
            int y = getContentY();
            IconStore.draw(g, IconStore.mod(mod), x, y, 24);
            int room = getContentWidth() - 30;
            g.text(font, fit(mod.getMetadata().getName(), room), x + 29, y + 3, 0xFFFFFFFF);
            g.text(font, fit(mod.getMetadata().getVersion().getFriendlyString(), room), x + 29, y + 14, 0xFFA0A0A0);
        }

        String fit(String s, int room) {
            return font.width(s) <= room ? s : font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
        }
    }
}
