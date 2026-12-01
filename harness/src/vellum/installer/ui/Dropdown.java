package vellum.installer.ui;

import java.awt.Color;
import java.awt.Shape;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

public final class Dropdown extends Widget {
    public static final float ROW = 32f;
    public static final int MAX_ROWS = 7;

    private final List<String> items = new ArrayList<>();
    private int selected = -1;
    private int highlight = -1;
    private int scroll;
    private boolean open;
    private final Anim openAnim;
    private IntConsumer onChange = i -> {
    };

    public Dropdown(Scene scene, String id) {
        super(scene, id);
        this.openAnim = scene.anim(0f, 22f);
    }

    public void onChange(IntConsumer c) {
        onChange = c;
    }

    public List<String> items() {
        return items;
    }

    public int selected() {
        return selected;
    }

    public String selectedText() {
        return selected >= 0 && selected < items.size() ? items.get(selected) : "";
    }

    public boolean isOpen() {
        return open;
    }

    public int highlight() {
        return highlight;
    }

    public void setItems(List<String> list, int select) {
        items.clear();
        items.addAll(list);
        selected = items.isEmpty() ? -1 : Math.max(0, Math.min(items.size() - 1, select));
        highlight = selected;
        scroll = 0;
        close();
        scene.invalidate();
    }

    public void select(int i) {
        int n = Math.max(-1, Math.min(items.size() - 1, i));
        if (n != selected && n >= 0) {
            selected = n;
            scene.invalidate();
            onChange.accept(n);
        }
    }

    public int visibleRows() {
        return Math.min(MAX_ROWS, items.size());
    }

    public float popupHeight() {
        return visibleRows() * ROW + 12f;
    }

    public boolean opensUp() {
        return y + h + 6 + popupHeight() > scene.height() - 8 && y - 6 - popupHeight() >= 8;
    }

    public float popupY() {
        return opensUp() ? y - 6 - popupHeight() : y + h + 6;
    }

    public int rowAt(float px, float py) {
        float py0 = popupY() + 6f;
        if (px < x || px >= x + w || py < py0 || py >= py0 + visibleRows() * ROW) {
            return -1;
        }
        return scroll + (int) ((py - py0) / ROW);
    }

    public boolean inPopup(float px, float py) {
        return open && px >= x && px < x + w && py >= popupY() && py < popupY() + popupHeight();
    }

    @Override
    public Widget hit(float px, float py) {
        return contains(px, py) || inPopup(px, py) ? this : null;
    }

    @Override
    public boolean focusable() {
        return true;
    }

    public void openList() {
        if (items.isEmpty() || open) {
            return;
        }
        open = true;
        highlight = selected < 0 ? 0 : selected;
        ensureVisible();
        openAnim.to(1f);
        scene.popupOpened(this);
    }

    public void close() {
        if (open) {
            open = false;
            openAnim.to(0f);
            scene.popupClosed(this);
            scene.invalidate();
        }
    }

    @Override
    public boolean overlayOpen() {
        return open || openAnim.get() > 0.01f;
    }

    @Override
    public void closeOverlay() {
        open = false;
        openAnim.to(0f);
    }

    private void ensureVisible() {
        if (highlight < scroll) {
            scroll = highlight;
        }
        if (highlight >= scroll + visibleRows()) {
            scroll = highlight - visibleRows() + 1;
        }
        scroll = Math.max(0, Math.min(Math.max(0, items.size() - visibleRows()), scroll));
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        if (contains(px, py)) {
            if (open) {
                close();
            } else {
                openList();
            }
            return;
        }
        int row = rowAt(px, py);
        if (row >= 0 && row < items.size()) {
            select(row);
            close();
        }
    }

    @Override
    public void mouseMove(float px, float py) {
        if (open) {
            int row = rowAt(px, py);
            if (row >= 0 && row < items.size() && row != highlight) {
                highlight = row;
                scene.invalidate();
            }
        }
    }

    @Override
    public boolean wheel(float px, float py, float amount) {
        if (open && inPopup(px, py)) {
            scroll = Math.max(0, Math.min(Math.max(0, items.size() - visibleRows()), scroll + (amount > 0 ? 1 : -1)));
            scene.invalidate();
            return true;
        }
        return false;
    }

    @Override
    public boolean key(Key k) {
        int code = k.code();
        if (open) {
            if (code == KeyEvent.VK_DOWN) {
                highlight = Math.min(items.size() - 1, highlight + 1);
            } else if (code == KeyEvent.VK_UP) {
                highlight = Math.max(0, highlight - 1);
            } else if (code == KeyEvent.VK_HOME) {
                highlight = 0;
            } else if (code == KeyEvent.VK_END) {
                highlight = items.size() - 1;
            } else if (code == KeyEvent.VK_PAGE_DOWN) {
                highlight = Math.min(items.size() - 1, highlight + MAX_ROWS);
            } else if (code == KeyEvent.VK_PAGE_UP) {
                highlight = Math.max(0, highlight - MAX_ROWS);
            } else if (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE) {
                select(highlight);
                close();
                return true;
            } else if (code == KeyEvent.VK_ESCAPE) {
                close();
                return true;
            } else {
                return false;
            }
            ensureVisible();
            scene.invalidate();
            return true;
        }
        if (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_SPACE || code == KeyEvent.VK_DOWN && k.alt()) {
            openList();
            return true;
        }
        if (code == KeyEvent.VK_DOWN) {
            select(selected + 1);
            return true;
        }
        if (code == KeyEvent.VK_UP) {
            select(selected - 1);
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
        float arc = 12f;
        float hv = hover.get();
        d.fill(x, y, w, h, arc, c.background);
        float emph = Math.max(Math.max(hv * 0.6f, focusAnim.get()), openAnim.get());
        d.stroke(x, y, w, h, arc, Colors.over(c.line, c.violet, emph), 1f);
        d.ring(x, y, w, h, arc, focusAnim.get());
        java.awt.Shape old = d.g.getClip();
        d.g.clip(new java.awt.geom.Rectangle2D.Float(x + 8, y, w - 40, h));
        d.textLeftMid(TextWrap.fitRight(selectedText(), Type.body(13.5f, false), w - 52), x + 14, y, h, Type.body(13.5f, false), enabled() ? c.text : c.muted);
        d.g.setClip(old);
        d.chevron(x + w - 20, y + h / 2f, 4.5f, Colors.over(c.muted, c.violet, openAnim.get()), openAnim.get() > 0.5f);
    }

    @Override
    public void paintOverlay(Draw d) {
        Colors c = d.c;
        float t = openAnim.get();
        float py = popupY();
        float ph = popupHeight();
        float slide = (1f - t) * (opensUp() ? 6f : -6f);
        d.g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, t))));
        d.shadow(x, py + slide, w, ph, 12, 16, c.dark ? 0.7f : 0.22f);
        d.fill(x, py + slide, w, ph, 12, c.raised);
        d.stroke(x, py + slide, w, ph, 12, c.line, 1f);
        Shape old = d.g.getClip();
        d.g.clip(Draw.round(x, py + slide + 2, w, ph - 4, 10));
        for (int r = 0; r < visibleRows(); r++) {
            int i = scroll + r;
            if (i >= items.size()) {
                break;
            }
            float ry = py + slide + 6 + r * ROW;
            if (i == highlight) {
                d.fill(x + 6, ry, w - 12, ROW - 2, 8, Colors.alpha(c.violet, c.dark ? 0.32f : 0.20f));
            }
            Color col = i == selected ? c.violet : c.text;
            d.textLeftMid(TextWrap.fitRight(items.get(i), Type.body(13.5f, i == selected), w - 66), x + 18, ry, ROW - 2, Type.body(13.5f, i == selected), i == selected ? Colors.over(c.violet, c.text, c.dark ? 0.4f : 0f) : c.text);
            if (i == selected) {
                d.check(x + w - 34, ry + 4, 20, col);
            }
        }
        d.g.setClip(old);
        if (items.size() > visibleRows()) {
            float track = ph - 16f;
            float thumb = Math.max(18f, track * visibleRows() / items.size());
            float ty = py + slide + 8 + (track - thumb) * scroll / Math.max(1, items.size() - visibleRows());
            d.fill(x + w - 8, ty, 3, thumb, 1.5f, c.line);
        }
        d.g.setComposite(java.awt.AlphaComposite.SrcOver);
    }
}
