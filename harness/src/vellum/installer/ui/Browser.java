package vellum.installer.ui;

import java.awt.Font;
import java.awt.Shape;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.function.Consumer;

public final class Browser extends Widget {
    public static final float ROW = 34f;

    private FolderModel model;
    private int selected;
    private float scroll;
    private final Anim appear;
    private Consumer<Path> onChoose = p -> {
    };
    private final Button choose;
    private final Button cancel;
    private final Button up;

    public Browser(Scene scene, String id) {
        super(scene, id);
        this.appear = scene.anim(0f, 16f);
        this.visible = false;
        choose = new Button(scene, id + "-select", "Select this folder", Button.Style.PRIMARY);
        cancel = new Button(scene, id + "-cancel", "Cancel", Button.Style.FLAT);
        up = new Button(scene, id + "-up", "Up", Button.Style.FLAT);
        choose.onClick(this::accept);
        cancel.onClick(this::close);
        up.onClick(() -> {
            if (model.up()) {
                selected = 0;
                scroll = 0;
                scene.invalidate();
            }
        });
        kids.add(choose);
        kids.add(cancel);
        kids.add(up);
    }

    public float appear() {
        return appear.get();
    }

    public boolean isOpen() {
        return visible;
    }

    public FolderModel model() {
        return model;
    }

    public int selected() {
        return selected;
    }

    public void open(Path start, Consumer<Path> done) {
        model = new FolderModel(start);
        onChoose = done;
        selected = 0;
        scroll = 0;
        visible = true;
        appear.snap(0f);
        appear.to(1f);
        scene.relayout();
        scene.setModal(this);
    }

    public void close() {
        visible = false;
        appear.snap(0f);
        scene.setModal(null);
        scene.setFocus(null);
        scene.invalidate();
        Widget back = restore;
        if (back != null) {
            scene.setFocus(back);
        }
    }

    private Widget restore;

    public void rememberFocus(Widget w) {
        restore = w;
    }

    private void accept() {
        Path p = model.current();
        close();
        onChoose.accept(p);
    }

    @Override
    public void bounds(float nx, float ny, float nw, float nh) {
        super.bounds(nx, ny, nw, nh);
        float by = ny + nh - 20 - 44;
        choose.bounds(nx + nw - 24 - 190, by, 190, 44);
        cancel.bounds(choose.x - 12 - 96, by + 4, 96, 36);
        up.bounds(nx + 24, by + 4, 72, 36);
    }

    public float listTop() {
        return y + 112f;
    }

    public float listHeight() {
        return y + h - 20 - 44 - 16 - listTop();
    }

    public int visibleRows() {
        return Math.max(1, (int) (listHeight() / ROW));
    }

    private float maxScroll() {
        return Math.max(0f, model.entries().size() * ROW - listHeight());
    }

    private void ensureVisible() {
        float top = selected * ROW;
        if (top < scroll) {
            scroll = top;
        }
        if (top + ROW > scroll + listHeight()) {
            scroll = top + ROW - listHeight();
        }
        scroll = Math.max(0f, Math.min(maxScroll(), scroll));
    }

    public int rowAt(float px, float py) {
        if (px < x + 20 || px > x + w - 20 || py < listTop() || py > listTop() + listHeight()) {
            return -1;
        }
        int i = (int) ((py - listTop() + scroll) / ROW);
        return i >= 0 && i < model.entries().size() ? i : -1;
    }

    private void enter(int i) {
        if (model.enter(i)) {
            selected = 0;
            scroll = 0;
            scene.invalidate();
        }
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public Widget hit(float px, float py) {
        return contains(px, py) ? this : null;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        int r = rowAt(px, py);
        if (r >= 0) {
            selected = r;
            if (clicks >= 2) {
                enter(r);
            }
        }
    }

    @Override
    public boolean wheel(float px, float py, float amount) {
        scroll = Math.max(0f, Math.min(maxScroll(), scroll + amount * ROW * 2));
        scene.invalidate();
        return true;
    }

    @Override
    public boolean key(Key k) {
        int c = k.code();
        int n = model.entries().size();
        if (c == KeyEvent.VK_ESCAPE) {
            close();
            return true;
        }
        if (c == KeyEvent.VK_DOWN) {
            selected = Math.min(n - 1, selected + 1);
        } else if (c == KeyEvent.VK_UP) {
            selected = Math.max(0, selected - 1);
        } else if (c == KeyEvent.VK_PAGE_DOWN) {
            selected = Math.min(n - 1, selected + visibleRows());
        } else if (c == KeyEvent.VK_PAGE_UP) {
            selected = Math.max(0, selected - visibleRows());
        } else if (c == KeyEvent.VK_HOME) {
            selected = 0;
        } else if (c == KeyEvent.VK_END) {
            selected = Math.max(0, n - 1);
        } else if (c == KeyEvent.VK_ENTER && k.ctrl()) {
            accept();
            return true;
        } else if (c == KeyEvent.VK_ENTER || c == KeyEvent.VK_RIGHT || c == KeyEvent.VK_SPACE) {
            enter(selected);
            return true;
        } else if (c == KeyEvent.VK_BACK_SPACE || c == KeyEvent.VK_LEFT) {
            if (model.up()) {
                selected = 0;
                scroll = 0;
            }
            return true;
        } else {
            return false;
        }
        ensureVisible();
        return true;
    }

    @Override
    public int cursor(float px, float py) {
        return rowAt(px, py) >= 0 ? 12 : 0;
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float t = appear.get();
        float dy = 0f;
        d.g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, t))));
        d.g.translate(0, dy);
        d.shadow(x, y, w, h, 20, 28, c.dark ? 0.85f : 0.30f);
        d.fill(x, y, w, h, 20, c.panel);
        d.stroke(x, y, w, h, 20, c.line, 1f);
        d.text("Choose a folder", x + 24, y + 22 + Type.ascent(Type.display(22f)), Type.display(22f), c.text);
        Font pf = Type.mono(12f);
        d.fill(x + 24, y + 62, w - 48, 34, 10, c.background);
        d.stroke(x + 24, y + 62, w - 48, 34, 10, c.line, 1f);
        d.textLeftMid(TextWrap.fitLeft(model.current().toString(), pf, w - 80), x + 38, y + 62, 34, pf, c.muted);
        float lt = listTop();
        float lh = listHeight();
        d.fill(x + 20, lt, w - 40, lh, 12, c.background);
        Shape old = d.g.getClip();
        d.g.clip(Draw.round(x + 20, lt, w - 40, lh, 12));
        Font f = Type.body(13.5f, false);
        var entries = model.entries();
        for (int i = 0; i < entries.size(); i++) {
            float ry = lt + i * ROW - scroll;
            if (ry + ROW < lt || ry > lt + lh) {
                continue;
            }
            boolean sel = i == selected;
            if (sel) {
                d.fill(x + 26, ry + 2, w - 52, ROW - 4, 8, Colors.alpha(c.violet, c.dark ? 0.32f : 0.20f));
                if (focused) {
                    d.stroke(x + 26, ry + 2, w - 52, ROW - 4, 8, c.violet, 1.5f);
                }
            }
            String name = entries.get(i);
            boolean isUp = name.equals(FolderModel.UP);
            folder(d, x + 40, ry + (ROW - 16) / 2f, isUp ? c.muted : c.gold);
            d.textLeftMid(isUp ? ".. (up one folder)" : name, x + 68, ry, ROW, f, isUp ? c.muted : c.text);
        }
        if (entries.isEmpty()) {
            d.textLeftMid("No folders here", x + 40, lt, ROW, f, c.muted);
        }
        d.g.setClip(old);
        if (maxScroll() > 0) {
            float thumb = Math.max(24f, lh * lh / (entries.size() * ROW));
            float ty = lt + (lh - thumb) * scroll / maxScroll();
            d.fill(x + w - 28, ty + 2, 4, thumb - 4, 2, c.line);
        }
        if (!model.error().isEmpty()) {
            d.textLeftMid(model.error(), x + 120, y + h - 64, 36, Type.body(12f, false), c.error);
        }
        d.g.translate(0, -dy);
        d.g.setComposite(java.awt.AlphaComposite.SrcOver);
    }

    private static void folder(Draw d, float fx, float fy, java.awt.Color col) {
        d.fill(fx, fy + 2, 7, 5, 2, col);
        d.fill(fx, fy + 4, 20, 12, 3, col);
    }
}
