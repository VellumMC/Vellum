package vellum.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.network.chat.Component;

/** A scrolling list of two-line rows holding values of one type. */
final class PickList<T> extends ObjectSelectionList<PickList.Row<T>> {
    private final Consumer<T> onPick;

    PickList(int width, int height, int top, Consumer<T> onPick) {
        super(Minecraft.getInstance(), width, height, top, 28);
        this.onPick = onPick;
    }

    void fill(List<T> items, Function<T, String> title, Function<T, String> sub) {
        List<Row<T>> rows = new ArrayList<>();
        for (T item : items) {
            rows.add(new Row<>(item, title.apply(item), sub.apply(item)));
        }
        replaceEntries(rows);
        super.setSelected(null);
        onPick.accept(null);
    }

    T picked() {
        Row<T> r = getSelected();
        return r == null ? null : r.value;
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
    public void setSelected(Row<T> e) {
        super.setSelected(e);
        onPick.accept(e == null ? null : e.value);
    }

    static final class Row<T> extends ObjectSelectionList.Entry<Row<T>> {
        final T value;
        final String title;
        final String sub;

        Row(T value, String title, String sub) {
            this.value = value;
            this.title = title;
            this.sub = sub;
        }

        @Override
        public Component getNarration() {
            return Component.literal(title);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta) {
            var font = Minecraft.getInstance().font;
            int room = getContentWidth() - 4;
            g.text(font, fit(title, room), getContentX() + 2, getContentY() + 3, 0xFFFFFFFF);
            g.text(font, fit(sub, room), getContentX() + 2, getContentY() + 14, 0xFFA0A0A0);
        }

        static String fit(String s, int room) {
            var font = Minecraft.getInstance().font;
            return font.width(s) <= room ? s : font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
        }
    }
}
