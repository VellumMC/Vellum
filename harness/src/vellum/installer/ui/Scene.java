package vellum.installer.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import vellum.installer.Palette;

public final class Scene {
    public interface Host {
        void changed();

        void post(Runnable r);
    }

    public interface Layout {
        void layout(Scene scene, float width, float height);
    }

    public static final long BLINK_MILLIS = 530;

    private final List<Widget> widgets = new ArrayList<>();
    private final List<Anim> anims = new ArrayList<>();
    private Widget modal;
    private Widget focus;
    private Widget hover;
    private Widget pressed;
    private Widget popupOwner;
    private Palette from = Palette.DARK;
    private Palette to = Palette.DARK;
    private final Anim themeT = anim(1f, 5f);
    private Host host = new Host() {
        public void changed() {
        }

        public void post(Runnable r) {
            r.run();
        }
    };
    private Layout layout;
    private float width = 720;
    private float height = 600;
    private long time;
    private long lastInput;
    private int cursor;
    private boolean continuous;
    private ClipboardAccess clipboard = ClipboardAccess.memory();

    public Scene() {
        themeT.snap(1f);
    }

    public Anim anim(float initial, float rate) {
        Anim a = new Anim(initial, rate);
        anims.add(a);
        return a;
    }

    public void setHost(Host h) {
        host = h;
    }

    public void setLayout(Layout l) {
        layout = l;
        relayout();
    }

    public void setClipboard(ClipboardAccess c) {
        clipboard = c;
    }

    public ClipboardAccess clipboard() {
        return clipboard;
    }

    public <T extends Widget> T add(T w) {
        widgets.add(w);
        return w;
    }

    public List<Widget> widgets() {
        return widgets;
    }

    public Widget find(String id) {
        for (Widget w : widgets) {
            if (w.id.equals(id)) {
                return w;
            }
            for (Widget k : w.kids) {
                if (k.id.equals(id)) {
                    return k;
                }
            }
        }
        return null;
    }

    public void invalidate() {
        host.changed();
    }

    public void post(Runnable r) {
        host.post(r);
    }

    public float width() {
        return width;
    }

    public float height() {
        return height;
    }

    public void resize(float w, float h) {
        width = w;
        height = h;
        relayout();
        invalidate();
    }

    public void relayout() {
        if (layout != null) {
            layout.layout(this, width, height);
        }
    }

    public Palette target() {
        return to;
    }

    public void setPalette(Palette p, boolean animate) {
        if (p == to) {
            return;
        }
        from = to;
        to = p;
        themeT.snap(animate ? 0f : 1f);
        themeT.to(1f);
        invalidate();
    }

    public Colors colors() {
        return Colors.of(from, to, themeT.get());
    }

    public Widget modal() {
        return modal;
    }

    public void setModal(Widget w) {
        modal = w;
        if (w != null) {
            setFocus(w);
        }
        popupOwner = null;
        invalidate();
    }

    public Widget focus() {
        return focus;
    }

    public Widget hover() {
        return hover;
    }

    public void setFocus(Widget w) {
        if (focus == w) {
            return;
        }
        if (focus != null) {
            focus.setFocused(false);
        }
        focus = w;
        if (w != null) {
            w.setFocused(true);
        }
        lastInput = time;
        invalidate();
    }

    public List<Widget> focusOrder() {
        List<Widget> out = new ArrayList<>();
        if (modal != null) {
            out.add(modal);
            for (Widget k : modal.kids) {
                if (k.visible && k.enabled() && k.focusable()) {
                    out.add(k);
                }
            }
            return out;
        }
        for (Widget w : widgets) {
            if (w.visible && w.enabled() && w.focusable()) {
                out.add(w);
            }
        }
        return out;
    }

    public void moveFocus(boolean backwards) {
        List<Widget> order = focusOrder();
        if (order.isEmpty()) {
            return;
        }
        int i = order.indexOf(focus);
        int n = order.size();
        int next = i < 0 ? (backwards ? n - 1 : 0) : (i + (backwards ? n - 1 : 1)) % n;
        closePopup();
        setFocus(order.get(next));
    }

    public void closePopup() {
        if (popupOwner != null) {
            Widget w = popupOwner;
            popupOwner = null;
            w.closeOverlay();
            invalidate();
        }
    }

    public void popupOpened(Widget owner) {
        if (popupOwner != null && popupOwner != owner) {
            popupOwner.closeOverlay();
        }
        popupOwner = owner;
        invalidate();
    }

    public void popupClosed(Widget owner) {
        if (popupOwner == owner) {
            popupOwner = null;
        }
    }

    public Widget hitTest(float px, float py) {
        if (modal != null) {
            Widget h = modal.hit(px, py);
            if (h != null) {
                for (Widget k : modal.kids) {
                    if (k.visible && k.contains(px, py)) {
                        return k;
                    }
                }
                return h;
            }
            return modal;
        }
        if (popupOwner != null && popupOwner.hit(px, py) == popupOwner) {
            return popupOwner;
        }
        for (int i = widgets.size() - 1; i >= 0; i--) {
            Widget w = widgets.get(i);
            if (w.visible && w.hit(px, py) != null) {
                return w;
            }
        }
        return null;
    }

    public void mouseMove(float px, float py) {
        if (pressed != null) {
            pressed.mouseDrag(px, py);
            return;
        }
        Widget h = hitTest(px, py);
        if (h != hover) {
            if (hover != null) {
                hover.setHovered(false);
            }
            hover = h;
            if (h != null && h.enabled()) {
                h.setHovered(true);
            }
        }
        if (h != null) {
            h.mouseMove(px, py);
            cursor = h.enabled() ? h.cursor(px, py) : 0;
        } else {
            cursor = 0;
        }
    }

    public int cursor() {
        return cursor;
    }

    public void mouseDown(float px, float py, int clicks, boolean shift) {
        lastInput = time;
        Widget h = hitTest(px, py);
        if (popupOwner != null && h != popupOwner) {
            closePopup();
            if (modal == null) {
                return;
            }
        }
        if (h == null || !h.enabled()) {
            if (h == null) {
                setFocus(null);
            }
            return;
        }
        if (h.focusable()) {
            setFocus(h);
        }
        pressed = h;
        h.press.to(1f);
        h.mouseDown(px, py, clicks, shift);
        invalidate();
    }

    public void mouseUp(float px, float py) {
        Widget p = pressed;
        pressed = null;
        if (p != null) {
            p.press.to(0f);
            p.mouseUp(px, py);
            invalidate();
        }
        mouseMove(px, py);
    }

    public void mouseExit() {
        if (pressed == null && hover != null) {
            hover.setHovered(false);
            hover = null;
            cursor = 0;
        }
    }

    public void wheel(float px, float py, float amount) {
        Widget h = hitTest(px, py);
        if (h != null && h.enabled()) {
            h.wheel(px, py, amount);
        }
    }

    public void key(Key k) {
        lastInput = time;
        if (k.code() == KeyEvent.VK_TAB && !k.ctrl() && !k.alt()) {
            moveFocus(k.shift());
            return;
        }
        if (k.code() == KeyEvent.VK_ESCAPE) {
            if (popupOwner != null) {
                closePopup();
                return;
            }
        }
        if (focus != null && focus.enabled() && focus.key(k)) {
            invalidate();
            return;
        }
        if (k.code() == KeyEvent.VK_ESCAPE && modal != null) {
            modal.key(k);
        }
    }

    public void typed(char c) {
        lastInput = time;
        if (focus != null && focus.enabled()) {
            focus.typed(c);
            invalidate();
        }
    }

    public void setContinuous(boolean on) {
        continuous = on;
    }

    public boolean animating() {
        if (continuous) {
            return true;
        }
        for (Anim a : anims) {
            if (a.active()) {
                return true;
            }
        }
        return false;
    }

    public boolean needsBlink() {
        return focus instanceof Field && focus.enabled();
    }

    public boolean caretOn() {
        return ((time - lastInput) / BLINK_MILLIS) % 2 == 0;
    }

    public long time() {
        return time;
    }

    public void tick(long millis) {
        time += millis;
        float s = millis / 1000f;
        for (Anim a : anims) {
            a.step(s);
        }
        invalidate();
    }

    public void settle() {
        for (Anim a : anims) {
            a.snapToTarget();
        }
    }

    public void render(Graphics2D g) {
        Colors c = colors();
        Draw d = new Draw(g, c);
        g.setColor(c.background);
        g.fillRect(0, 0, (int) Math.ceil(width), (int) Math.ceil(height));
        glowBackdrop(d);
        for (Widget w : widgets) {
            if (w.visible && w != modal) {
                w.paint(d);
            }
        }
        for (Widget w : widgets) {
            if (w.visible && w != modal && w.overlayOpen()) {
                w.paintOverlay(d);
            }
        }
        if (modal != null) {
            float appear = modal instanceof Browser b ? b.appear() : 1f;
            Color dim = Colors.alpha(c.dark ? Color.BLACK : new Color(0x1B1830), (c.dark ? 0.62f : 0.38f) * appear);
            g.setColor(dim);
            g.fillRect(0, 0, (int) Math.ceil(width), (int) Math.ceil(height));
            modal.paint(d);
            for (Widget k : modal.kids) {
                if (k.visible) {
                    k.paint(d);
                }
            }
            modal.paintOverlay(d);
        }
    }

    private void glowBackdrop(Draw d) {
        Colors c = d.c;
        float r = Math.max(width, height) * 0.7f;
        java.awt.RadialGradientPaint p = new java.awt.RadialGradientPaint(width * 0.12f, -height * 0.05f, r, new float[]{0f, 1f},
                new Color[]{Colors.alpha(c.violet, c.dark ? 0.16f : 0.10f), Colors.alpha(c.violet, 0f)});
        d.g.setPaint(p);
        d.g.fillRect(0, 0, (int) Math.ceil(width), (int) Math.ceil(height));
        java.awt.RadialGradientPaint q = new java.awt.RadialGradientPaint(width * 0.95f, height * 1.02f, r * 0.8f, new float[]{0f, 1f},
                new Color[]{Colors.alpha(c.blue, c.dark ? 0.10f : 0.07f), Colors.alpha(c.blue, 0f)});
        d.g.setPaint(q);
        d.g.fillRect(0, 0, (int) Math.ceil(width), (int) Math.ceil(height));
    }
}
