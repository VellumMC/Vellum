package vellum.ui;

import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A row of filter chips where one is picked. */
final class Chips extends AbstractWidget {
    final List<String> labels;
    final IntConsumer onPick;
    int picked;

    Chips(int x, int y, List<String> labels, IntConsumer onPick) {
        super(x, y, 10, 16, Component.literal("Filters"));
        this.labels = labels;
        this.onPick = onPick;
        Font font = Minecraft.getInstance().font;
        int w = 0;
        for (String l : labels) {
            w += font.width(l) + 16;
        }
        setWidth(w);
    }

    int at(double mx) {
        Font font = Minecraft.getInstance().font;
        int x = getX();
        for (int i = 0; i < labels.size(); i++) {
            int w = font.width(labels.get(i)) + 12;
            if (mx >= x && mx < x + w) {
                return i;
            }
            x += w + 4;
        }
        return -1;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubled) {
        int i = at(event.x());
        if (i >= 0) {
            picked = i;
            onPick.accept(i);
        }
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Font font = Minecraft.getInstance().font;
        int x = getX();
        int over = isMouseOver(mouseX, mouseY) ? at(mouseX) : -1;
        for (int i = 0; i < labels.size(); i++) {
            int w = font.width(labels.get(i)) + 12;
            g.fill(x, getY(), x + w, getY() + 16, i == picked ? Style.EDGE : 0xFF000000);
            g.fill(x + 1, getY() + 1, x + w - 1, getY() + 15, i == picked ? Style.PICKED_FACE : i == over ? Style.ROW_HOVER : Style.ROW);
            g.text(font, labels.get(i), x + 6, getY() + 4, Style.WHITE);
            x += w + 4;
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.literal("Filter: " + labels.get(picked)));
    }
}
