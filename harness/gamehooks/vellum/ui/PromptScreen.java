package vellum.ui;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Asks for one line of text. */
final class PromptScreen extends Screen {
    final Screen parent;
    final String ask;
    final Consumer<String> done;
    EditBox box;

    PromptScreen(Screen parent, String title, String ask, Consumer<String> done) {
        super(Component.literal(title));
        this.parent = parent;
        this.ask = ask;
        this.done = done;
    }

    @Override
    protected void init() {
        box = new EditBox(font, width / 2 - 100, height / 2 - 10, 200, 20, Component.literal(ask));
        box.setMaxLength(64);
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(Component.literal("Create"), b -> {
            Minecraft.getInstance().setScreenAndShow(parent);
            done.accept(box.getValue());
        }).bounds(width / 2 - 100, height / 2 + 16, 98, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(width / 2 + 2, height / 2 + 16, 98, 20).build());
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, height / 2 - 40, 0xFFFFFFFF);
        g.centeredText(font, ask, width / 2, height / 2 - 26, 0xFFA0A0A0);
    }
}
