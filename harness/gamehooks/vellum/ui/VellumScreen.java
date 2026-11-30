package vellum.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.Packs;

public final class VellumScreen extends Screen {
    final Screen parent;

    public VellumScreen(Screen parent) {
        super(Component.literal("Vellum"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 - 100, height - 28, 200, 20).build());
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, 16, 0xFFFFFFFF);
        g.centeredText(font, "Configuration is not available yet", width / 2, 32, 0xFFA0A0A0);
        int y = 56;
        String active = Packs.active();
        g.text(font, "Active modpack: " + (active.isEmpty() ? "none" : active), width / 2 - 140, y, 0xFFFFFFFF);
        y += 16;
        g.text(font, "Installed modpacks", width / 2 - 140, y, 0xFFFFFFFF);
        y += 12;
        for (Packs.Pack p : Packs.list()) {
            IconStore.draw(g, IconStore.pack(p.id(), ""), width / 2 - 140, y - 4, 16);
            g.text(font, p.name() + " (" + p.mods() + (p.mods() == 1 ? " mod) " : " mods) ") + String.join(", ", p.servers()), width / 2 - 120, y, 0xFFA0A0A0);
            y += 18;
        }
    }
}
