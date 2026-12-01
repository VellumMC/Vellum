package vellum.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Icon tiles in a scrolling grid, one of them picked. */
final class TileGrid<T> extends AbstractWidget {
    static final int TW = 64;
    static final int TH = 42;
    static final int GAP = 4;

    record Tile<T>(T value, String name, Function<T, IconStore.Icon> icon) {
    }

    final Consumer<T> onPick;
    final List<Tile<T>> tiles = new ArrayList<>();
    int picked = -1;
    int scroll;

    TileGrid(int x, int y, int width, int height, Consumer<T> onPick) {
        super(x, y, width, height, Component.literal("Mods"));
        this.onPick = onPick;
    }

    void fill(List<T> items, Function<T, String> name, Function<T, IconStore.Icon> icon) {
        tiles.clear();
        for (T item : items) {
            tiles.add(new Tile<>(item, name.apply(item), icon));
        }
        scroll = 0;
        picked = -1;
        onPick.accept(null);
    }

    void select(T value) {
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).value() == value) {
                choose(i);
                return;
            }
        }
    }

    void choose(int i) {
        picked = i;
        if (i >= 0) {
            int row = i / cols();
            int top = row * (TH + GAP);
            if (top < scroll) {
                scroll = top;
            } else if (top + TH > scroll + getHeight()) {
                scroll = top + TH - getHeight();
            }
        }
        onPick.accept(i < 0 ? null : tiles.get(i).value());
    }

    int cols() {
        return Math.max(1, (getWidth() + GAP) / (TW + GAP));
    }

    int most() {
        int rows = (tiles.size() + cols() - 1) / cols();
        return Math.max(0, rows * (TH + GAP) - GAP - getHeight());
    }

    int indexAt(double mx, double my) {
        double lx = mx - getX();
        double ly = my - getY() + scroll;
        if (lx < 0 || ly < 0) {
            return -1;
        }
        int col = (int) (lx / (TW + GAP));
        int row = (int) (ly / (TH + GAP));
        if (col >= cols() || lx % (TW + GAP) >= TW || ly % (TH + GAP) >= TH) {
            return -1;
        }
        int i = row * cols() + col;
        return i < tiles.size() ? i : -1;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubled) {
        int i = indexAt(event.x(), event.y());
        if (i >= 0) {
            choose(i);
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        scroll = Math.clamp(scroll - (int) Math.signum(sy) * 24, 0, most());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int step = switch (event.key()) {
            case 263 -> -1;
            case 262 -> 1;
            case 265 -> -cols();
            case 264 -> cols();
            default -> 0;
        };
        if (step == 0 || tiles.isEmpty()) {
            return super.keyPressed(event);
        }
        choose(Math.clamp((picked < 0 ? 0 : picked) + step, 0, tiles.size() - 1));
        return true;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Font font = Minecraft.getInstance().font;
        scroll = Math.clamp(scroll, 0, most());
        int over = isMouseOver(mouseX, mouseY) ? indexAt(mouseX, mouseY) : -1;
        g.enableScissor(getX(), getY(), getX() + getWidth(), getY() + getHeight());
        for (int i = 0; i < tiles.size(); i++) {
            int x = getX() + (i % cols()) * (TW + GAP);
            int y = getY() + (i / cols()) * (TH + GAP) - scroll;
            if (y + TH < getY() || y > getY() + getHeight()) {
                continue;
            }
            Tile<T> t = tiles.get(i);
            boolean on = i == picked;
            g.fill(x, y, x + TW, y + TH, on ? Style.EDGE : 0xFF000000);
            g.fill(x + 1, y + 1, x + TW - 1, y + TH - 1, on ? Style.PICKED_FACE : i == over ? Style.ROW_HOVER : Style.ROW);
            IconStore.Icon icon = t.icon().apply(t.value());
            if (icon != null) {
                IconStore.draw(g, icon, x + (TW - 24) / 2, y + 5, 24);
            }
            String label = PickList.Row.fit(t.name(), TW - 6);
            g.text(font, label, x + (TW - font.width(label)) / 2, y + TH - 12, Style.WHITE);
        }
        g.disableScissor();
        if (most() > 0) {
            int bar = Math.max(12, getHeight() * getHeight() / (getHeight() + most()));
            int by = getY() + (getHeight() - bar) * scroll / most();
            g.fill(getX() + getWidth() - 3, by, getX() + getWidth(), by + bar, Style.EDGE);
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, Component.literal(picked < 0 ? "Mods" : tiles.get(picked).name()));
    }
}
