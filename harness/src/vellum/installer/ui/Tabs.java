package vellum.installer.ui;

import java.awt.Color;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.IntConsumer;

public final class Tabs extends Widget {
    private final List<String> names;
    private int selected;
    private final Anim slide;
    private IntConsumer onChange = i -> {
    };

    public Tabs(Scene scene, String id, List<String> names) {
        super(scene, id);
        this.names = names;
        this.slide = scene.anim(0f, 14f);
    }

    public void onChange(IntConsumer c) {
        onChange = c;
    }

    public int selected() {
        return selected;
    }

    public List<String> names() {
        return names;
    }

    public void select(int index) {
        int i = Math.max(0, Math.min(names.size() - 1, index));
        if (i != selected) {
            selected = i;
            slide.to(i);
            onChange.accept(i);
            scene.invalidate();
        }
    }

    public int indexAt(float px) {
        float seg = w / names.size();
        return Math.max(0, Math.min(names.size() - 1, (int) ((px - x) / seg)));
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        select(indexAt(px));
    }

    @Override
    public boolean key(Key k) {
        if (k.code() == KeyEvent.VK_LEFT || k.code() == KeyEvent.VK_UP) {
            select(selected - 1);
            return true;
        }
        if (k.code() == KeyEvent.VK_RIGHT || k.code() == KeyEvent.VK_DOWN) {
            select(selected + 1);
            return true;
        }
        if (k.code() == KeyEvent.VK_HOME) {
            select(0);
            return true;
        }
        if (k.code() == KeyEvent.VK_END) {
            select(names.size() - 1);
            return true;
        }
        return false;
    }

    @Override
    public int cursor(float px, float py) {
        return 12;
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float arc = h / 2f;
        d.fill(x, y, w, h, arc, c.background);
        d.stroke(x, y, w, h, arc, Colors.over(c.line, c.violet, 0.5f * hover.get()), 1f);
        float seg = (w - 8f) / names.size();
        float sx = x + 4f + seg * slide.get();
        d.glow(sx + 2, y + 6, seg - 4, h - 12, (h - 8) / 2f, c.violet, 10, c.dark ? 0.35f : 0.28f);
        d.gradient(sx, y + 4f, seg, h - 8f, (h - 8f) / 2f);
        for (int i = 0; i < names.size(); i++) {
            float near = 1f - Math.min(1f, Math.abs(slide.get() - i));
            Color col = Colors.over(c.muted, c.onAccent, near);
            d.textMid(names.get(i), x + 4f + seg * i, y, seg, h, Type.body(14f, true), col);
        }
        d.ring(x, y, w, h, arc, focusAnim.get());
    }
}
