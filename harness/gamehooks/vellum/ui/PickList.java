package vellum.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.network.chat.Component;

/** A scrolling list of cards, each with an optional icon, a title and a line under it. */
final class PickList<T> extends ObjectSelectionList<PickList.Row<T>> {
    private final Consumer<T> onPick;

    PickList(int width, int height, int top, Consumer<T> onPick) {
        this(width, height, top, 28, onPick);
    }

    PickList(int width, int height, int top, int rowHeight, Consumer<T> onPick) {
        super(Minecraft.getInstance(), width, height, top, rowHeight);
        this.onPick = onPick;
    }

    void fill(List<T> items, Function<T, String> title, Function<T, String> sub) {
        fill(items, title, sub, null);
    }

    void fill(List<T> items, Function<T, String> title, Function<T, String> sub, Function<T, IconStore.Icon> icon) {
        fill(items, title, sub, icon, false);
    }

    /** keepPlace leaves the scroll position and the picked row as they were, for a list that only grew. */
    void fill(List<T> items, Function<T, String> title, Function<T, String> sub, Function<T, IconStore.Icon> icon, boolean keepPlace) {
        T was = keepPlace ? picked() : null;
        double scrolled = scrollAmount();
        List<Row<T>> rows = new ArrayList<>();
        for (T item : items) {
            rows.add(new Row<>(this, item, title.apply(item), sub.apply(item), icon == null ? null : () -> icon.apply(item)));
        }
        replaceEntries(rows);
        super.setSelected(null);
        if (keepPlace) {
            setScrollAmount(scrolled);
            if (was != null) {
                select(was);
            }
        } else {
            onPick.accept(null);
        }
    }

    /** Selects the row holding this value, if there is one. */
    void select(T value) {
        for (Row<T> r : children()) {
            if (r.value == value) {
                setSelected(r);
                return;
            }
        }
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
        final PickList<T> list;
        final T value;
        final String title;
        final String sub;
        final java.util.function.Supplier<IconStore.Icon> icon;

        Row(PickList<T> list, T value, String title, String sub, java.util.function.Supplier<IconStore.Icon> icon) {
            this.list = list;
            this.value = value;
            this.title = title;
            this.sub = sub;
            this.icon = icon;
        }

        @Override
        public Component getNarration() {
            return Component.literal(title);
        }

        @Override
        public void extractContent(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta) {
            var font = Minecraft.getInstance().font;
            int x = getContentX();
            int y = getContentY();
            int w = getContentWidth();
            int h = getContentHeight() - 2;
            boolean picked = list.getSelected() == this;
            g.fill(x, y, x + w, y + h, picked ? Style.EDGE : 0xFF000000);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, picked ? Style.ROW_PICKED : hovered ? Style.ROW_HOVER : Style.ROW);
            int text = x + 5;
            if (icon != null) {
                int size = Math.min(32, h - 6);
                IconStore.Icon i = icon.get();
                if (i != null) {
                    IconStore.draw(g, i, x + 4, y + (h - size) / 2, size);
                } else {
                    g.fill(x + 4, y + (h - size) / 2, x + 4 + size, y + (h - size) / 2 + size, Style.DEEP);
                }
                text = x + size + 10;
            }
            int room = x + w - text - 4;
            int top = y + (h - 18) / 2;
            g.text(font, fit(title, room), text, top, Style.WHITE);
            g.text(font, fit(sub, room), text, top + 10, picked ? 0xFFD9D2F2 : Style.GREY);
        }

        static String fit(String s, int room) {
            var font = Minecraft.getInstance().font;
            return font.width(s) <= room ? s : font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
        }
    }
}
