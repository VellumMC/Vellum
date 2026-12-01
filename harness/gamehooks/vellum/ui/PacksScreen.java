package vellum.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import vellum.auto.Packs;

public final class PacksScreen extends VellumScreen {
    public PacksScreen(Screen parent) {
        super("Modpacks", parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int x = width / 2 - 140;
        int y = 40;
        String active = Packs.active();
        g.text(font, "Active modpack: " + (active.isEmpty() ? "none" : active), x, y, 0xFFFFFFFF);
        y += 18;
        if (Packs.list().isEmpty()) {
            g.text(font, "Servers that offer a modpack add it here.", x, y, 0xFFA0A0A0);
        }
        for (Packs.Pack p : Packs.list()) {
            IconStore.draw(g, IconStore.pack(p.id(), ""), x, y - 4, 16);
            g.text(font, p.name() + " (" + p.mods() + (p.mods() == 1 ? " mod) " : " mods) ") + String.join(", ", p.servers()), x + 20, y, 0xFFA0A0A0);
            y += 18;
        }
    }
}
