package vellum.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

public final class SettingsScreen extends VellumScreen {
    public SettingsScreen(Screen parent) {
        super("Vellum settings", parent);
    }

    @Override
    boolean showTitle() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(new TabBar(parent, 3, width));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, "There is nothing to configure yet.", width / 2, 60, 0xFFA0A0A0);
    }
}
