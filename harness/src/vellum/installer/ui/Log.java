package vellum.installer.ui;

import java.awt.Font;
import java.awt.Shape;
import java.util.ArrayList;
import java.util.List;

public final class Log extends Widget {
    public static final float LINE = 17f;
    public static final float PAD = 12f;

    private final List<String> raw = new ArrayList<>();
    private List<String> wrapped = new ArrayList<>();
    private float wrapWidth = -1;
    private float offset;
    private boolean stick = true;
    private boolean dragging;
    private float dragFrom;
    private float dragOffset;

    public Log(Scene scene, String id) {
        super(scene, id);
    }

    public void add(String text) {
        for (String l : text.split("\\R")) {
            raw.add(l);
        }
        wrapWidth = -1;
        rewrap();
        if (stick) {
            offset = maxOffset();
        }
        scene.invalidate();
    }

    public List<String> rawLines() {
        return raw;
    }

    public List<String> wrappedLines() {
        rewrap();
        return wrapped;
    }

    private Font font() {
        return Type.mono(12f);
    }

    private float textWidth() {
        return Math.max(40f, w - PAD * 2 - 8f);
    }

    private void rewrap() {
        if (wrapWidth == textWidth()) {
            return;
        }
        wrapWidth = textWidth();
        wrapped = new ArrayList<>();
        for (String r : raw) {
            wrapped.addAll(TextWrap.lines(r, font(), wrapWidth));
        }
    }

    private float viewHeight() {
        return h - 12f;
    }

    public float maxOffset() {
        rewrap();
        return Math.max(0f, wrapped.size() * LINE - viewHeight());
    }

    public float offset() {
        return offset;
    }

    public void scrollBy(float dy) {
        offset = Math.max(0f, Math.min(maxOffset(), offset + dy));
        stick = offset >= maxOffset() - 1f;
        scene.invalidate();
    }

    public boolean atBottom() {
        return stick;
    }

    private float thumbHeight() {
        float total = Math.max(1f, wrapped.size() * LINE);
        return Math.max(24f, viewHeight() * viewHeight() / total);
    }

    private float thumbY() {
        float room = viewHeight() - thumbHeight();
        float max = maxOffset();
        return y + 6f + (max <= 0 ? 0 : room * offset / max);
    }

    private boolean onThumb(float px, float py) {
        return maxOffset() > 0 && px >= x + w - 14 && py >= thumbY() && py <= thumbY() + thumbHeight();
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public boolean wheel(float px, float py, float amount) {
        scrollBy(amount * LINE * 3);
        return true;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        if (onThumb(px, py)) {
            dragging = true;
            dragFrom = py;
            dragOffset = offset;
        } else if (px >= x + w - 14 && maxOffset() > 0) {
            scrollBy(py < thumbY() ? -viewHeight() : viewHeight());
        }
    }

    @Override
    public void mouseDrag(float px, float py) {
        if (dragging) {
            float room = viewHeight() - thumbHeight();
            if (room > 0) {
                offset = Math.max(0f, Math.min(maxOffset(), dragOffset + (py - dragFrom) * maxOffset() / room));
                stick = offset >= maxOffset() - 1f;
                scene.invalidate();
            }
        }
    }

    @Override
    public void mouseUp(float px, float py) {
        dragging = false;
    }

    @Override
    public boolean key(Key k) {
        int c = k.code();
        if (c == java.awt.event.KeyEvent.VK_UP) {
            scrollBy(-LINE);
        } else if (c == java.awt.event.KeyEvent.VK_DOWN) {
            scrollBy(LINE);
        } else if (c == java.awt.event.KeyEvent.VK_PAGE_UP) {
            scrollBy(-viewHeight());
        } else if (c == java.awt.event.KeyEvent.VK_PAGE_DOWN) {
            scrollBy(viewHeight());
        } else if (c == java.awt.event.KeyEvent.VK_HOME) {
            scrollBy(-1e9f);
        } else if (c == java.awt.event.KeyEvent.VK_END) {
            scrollBy(1e9f);
        } else {
            return false;
        }
        return true;
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        d.fill(x, y, w, h, 14, c.background);
        d.stroke(x, y, w, h, 14, Colors.over(c.line, c.violet, focusAnim.get()), 1f);
        d.ring(x, y, w, h, 14, focusAnim.get() * 0.9f);
        rewrap();
        Shape old = d.g.getClip();
        d.g.clip(Draw.round(x + 1, y + 6, w - 2, h - 12, 8));
        Font f = font();
        float first = offset / LINE;
        for (int i = (int) first; i < wrapped.size(); i++) {
            float ly = y + 6 + i * LINE - offset;
            if (ly > y + h) {
                break;
            }
            d.text(wrapped.get(i), x + PAD, ly + 2 + Type.ascent(f), f, c.muted);
        }
        d.g.setClip(old);
        if (maxOffset() > 0) {
            float a = Math.max(hover.get(), dragging ? 1f : 0f);
            d.fill(x + w - 10, thumbY(), 4, thumbHeight(), 2, Colors.over(c.line, c.violet, 0.4f + 0.5f * a));
        }
    }
}
