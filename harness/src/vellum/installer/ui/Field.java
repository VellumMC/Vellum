package vellum.installer.ui;

import java.awt.Shape;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.util.function.Consumer;

public final class Field extends Widget {
    public static final float PAD = 14f;

    private final TextModel model = new TextModel();
    private String placeholder = "";
    private float scrollX;
    private Consumer<String> onChange = s -> {
    };
    private Runnable onEnter = () -> {
    };

    public Field(Scene scene, String id) {
        super(scene, id);
    }

    public TextModel model() {
        return model;
    }

    public String text() {
        return model.text();
    }

    public void setText(String t) {
        model.set(t);
        scrollX = 0;
        scene.invalidate();
    }

    public void placeholder(String p) {
        placeholder = p;
    }

    public void onChange(Consumer<String> c) {
        onChange = c;
    }

    public void onEnter(Runnable r) {
        onEnter = r;
    }

    private java.awt.Font font() {
        return Type.body(13.5f, false);
    }

    public float prefix(int i) {
        return Type.width(font(), model.text().substring(0, Math.max(0, Math.min(i, model.length()))));
    }

    public int indexAt(float px) {
        float rel = px - x - PAD + scrollX;
        String t = model.text();
        int lo = 0;
        int hi = t.length();
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            float a = prefix(mid);
            float b = prefix(mid + 1);
            if (rel < (a + b) / 2f) {
                hi = mid;
            } else {
                lo = mid + 1;
            }
        }
        return lo;
    }

    private void keepCaretVisible() {
        float cw = w - PAD * 2;
        float cx = prefix(model.caret());
        if (cx - scrollX > cw - 2) {
            scrollX = cx - cw + 2;
        }
        if (cx - scrollX < 0) {
            scrollX = cx;
        }
        float total = prefix(model.length());
        if (total - scrollX < cw && scrollX > 0) {
            scrollX = Math.max(0, total - cw + 2);
        }
    }

    private void changed() {
        keepCaretVisible();
        onChange.accept(model.text());
        scene.invalidate();
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        int i = indexAt(px);
        if (clicks >= 3) {
            model.selectAll();
        } else if (clicks == 2) {
            model.selectWordAt(i);
        } else {
            model.setCaret(i, shift);
        }
        keepCaretVisible();
    }

    @Override
    public void mouseDrag(float px, float py) {
        model.setCaret(indexAt(px), true);
        keepCaretVisible();
        scene.invalidate();
    }

    @Override
    public int cursor(float px, float py) {
        return 2;
    }

    @Override
    public boolean key(Key k) {
        int c = k.code();
        boolean word = k.ctrl();
        boolean shift = k.shift();
        if (k.ctrl() && !k.alt()) {
            if (c == KeyEvent.VK_A) {
                model.selectAll();
                scene.invalidate();
                return true;
            }
            if (c == KeyEvent.VK_C || c == KeyEvent.VK_INSERT) {
                model.copy(scene.clipboard());
                return true;
            }
            if (c == KeyEvent.VK_X) {
                model.cut(scene.clipboard());
                changed();
                return true;
            }
            if (c == KeyEvent.VK_V) {
                model.paste(scene.clipboard());
                changed();
                return true;
            }
        }
        if (k.shift() && c == KeyEvent.VK_INSERT) {
            model.paste(scene.clipboard());
            changed();
            return true;
        }
        switch (c) {
            case KeyEvent.VK_LEFT -> model.left(shift, word);
            case KeyEvent.VK_RIGHT -> model.right(shift, word);
            case KeyEvent.VK_HOME -> model.home(shift);
            case KeyEvent.VK_END -> model.end(shift);
            case KeyEvent.VK_BACK_SPACE -> {
                model.backspace(word);
                changed();
                return true;
            }
            case KeyEvent.VK_DELETE -> {
                model.delete(word);
                changed();
                return true;
            }
            case KeyEvent.VK_ENTER -> {
                onEnter.run();
                return true;
            }
            default -> {
                return false;
            }
        }
        keepCaretVisible();
        scene.invalidate();
        return true;
    }

    @Override
    public void typed(char ch) {
        if (ch >= 32 && ch != 127) {
            model.insert(String.valueOf(ch));
            changed();
        }
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float arc = 12f;
        d.fill(x, y, w, h, arc, c.background);
        float emph = Math.max(hover.get() * 0.55f, focusAnim.get());
        d.stroke(x, y, w, h, arc, Colors.over(c.line, c.violet, emph), 1f);
        d.ring(x, y, w, h, arc, focusAnim.get());
        Shape old = d.g.getClip();
        d.g.clip(new Rectangle2D.Float(x + PAD - 1, y + 2, w - PAD * 2 + 2, h - 4));
        java.awt.Font f = font();
        float baseline = y + (h - Type.height(f)) / 2f + Type.ascent(f);
        float tx = x + PAD - scrollX;
        if (model.length() == 0) {
            d.text(placeholder, x + PAD, baseline, f, Colors.alpha(c.muted, 0.8f));
        }
        if (model.hasSelection()) {
            float a = tx + prefix(model.selStart());
            float b = tx + prefix(model.selEnd());
            d.fill(a, y + 8, b - a, h - 16, 3, Colors.alpha(c.violet, focused ? 0.42f : 0.22f));
        }
        d.text(model.text(), tx, baseline, f, enabled() ? c.text : c.muted);
        if (focused && scene.caretOn()) {
            float cx = tx + prefix(model.caret());
            d.line(cx, y + 9, cx, y + h - 9, c.violet, 1.6f);
        }
        d.g.setClip(old);
    }

}
