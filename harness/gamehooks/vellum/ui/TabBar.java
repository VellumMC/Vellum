package vellum.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vellum.auto.Packs;

/** The strip across the top of every Vellum screen: Mods, Find mods, Modpacks and Settings. */
final class TabBar extends AbstractWidget {
    static final int HEIGHT = 30;
    static final String[] LABELS = {"Mods", "Find mods", "Modpacks", "Settings"};

    final Screen parent;
    final int active;

    TabBar(Screen parent, int active, int width) {
        super(0, 0, width, HEIGHT, Component.literal("Vellum menus"));
        this.parent = parent;
        this.active = active;
    }

    static Screen make(int tab, Screen parent) {
        return switch (tab) {
            case 0 -> new ModsScreen(parent);
            case 1 -> new ModBrowserScreen(parent, PackEditScreen.modsFolder(), "your mods folder", true);
            case 2 -> new PacksScreen(parent);
            default -> new SettingsScreen(parent);
        };
    }

    int left(int i) {
        Font font = Minecraft.getInstance().font;
        int x = 30;
        for (int k = 0; k < i; k++) {
            x += font.width(LABELS[k]) + 18;
        }
        return x;
    }

    int tabAt(double mx, double my) {
        if (my < 0 || my >= HEIGHT) {
            return -1;
        }
        Font font = Minecraft.getInstance().font;
        for (int i = 0; i < LABELS.length; i++) {
            if (mx >= left(i) && mx < left(i) + font.width(LABELS[i]) + 16) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubled) {
        int i = tabAt(event.x(), event.y());
        if (i >= 0 && i != active) {
            Minecraft.getInstance().setScreenAndShow(make(i, parent));
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Font font = Minecraft.getInstance().font;
        g.fill(0, 0, getWidth(), HEIGHT, Style.BODY);
        g.fill(0, HEIGHT - 1, getWidth(), HEIGHT, Style.EDGE);
        IconStore.draw(g, IconStore.logo(), 8, 7, 16);
        int over = tabAt(mouseX, mouseY);
        for (int i = 0; i < LABELS.length; i++) {
            int x = left(i);
            int w = font.width(LABELS[i]) + 16;
            if (i == active) {
                g.fill(x, 4, x + w, HEIGHT, Style.ROW);
                g.fill(x, HEIGHT - 2, x + w, HEIGHT, Style.GOLD);
            } else if (i == over) {
                g.fill(x, 4, x + w, HEIGHT - 1, 0xFF221B3C);
            }
            g.text(font, LABELS[i], x + 8, 13, i == active ? Style.WHITE : Style.GREY);
        }
        String active = Packs.active();
        String right = active.isEmpty() ? "Vellum " + vellum.hooks.BuildInfo.VERSION : "Pack " + active;
        g.text(font, right, getWidth() - 8 - font.width(right), 13, Style.GREY);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.literal("Vellum menus, " + LABELS[active] + " selected"));
    }
}
