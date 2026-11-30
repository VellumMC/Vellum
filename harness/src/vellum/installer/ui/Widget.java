package vellum.installer.ui;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

public abstract class Widget {
    public final String id;
    protected final Scene scene;
    public float x;
    public float y;
    public float w;
    public float h;
    public boolean visible = true;
    private boolean enabled = true;
    boolean hovered;
    boolean focused;
    protected final Anim hover;
    protected final Anim press;
    protected final Anim focusAnim;
    public final List<Widget> kids = new ArrayList<>();

    protected Widget(Scene scene, String id) {
        this.scene = scene;
        this.id = id;
        this.hover = scene.anim(0f, 16f);
        this.press = scene.anim(0f, 28f);
        this.focusAnim = scene.anim(0f, 18f);
    }

    public boolean enabled() {
        return enabled;
    }

    public void setEnabled(boolean on) {
        if (enabled != on) {
            enabled = on;
            if (!on && focused) {
                scene.moveFocus(true);
            }
            scene.invalidate();
        }
    }

    public void bounds(float nx, float ny, float nw, float nh) {
        x = nx;
        y = ny;
        w = nw;
        h = nh;
    }

    public boolean contains(float px, float py) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }

    public Widget hit(float px, float py) {
        return contains(px, py) ? this : null;
    }

    public boolean focusable() {
        return false;
    }

    public boolean isHovered() {
        return hovered;
    }

    public boolean isFocused() {
        return focused;
    }

    void setHovered(boolean on) {
        if (hovered != on) {
            hovered = on;
            hover.to(on ? 1f : 0f);
            if (!on) {
                press.to(0f);
            }
            scene.invalidate();
        }
    }

    void setFocused(boolean on) {
        if (focused != on) {
            focused = on;
            focusAnim.to(on ? 1f : 0f);
            focusChanged(on);
            scene.invalidate();
        }
    }

    public void setHoveredForRender(boolean on) {
        setHovered(on);
    }

    protected void focusChanged(boolean on) {
    }

    public abstract void paint(Draw d);

    public void paintOverlay(Draw d) {
    }

    public boolean overlayOpen() {
        return false;
    }

    public void closeOverlay() {
    }

    public void mouseDown(float px, float py, int clicks, boolean shift) {
    }

    public void mouseDrag(float px, float py) {
    }

    public void mouseUp(float px, float py) {
    }

    public void mouseMove(float px, float py) {
    }

    public boolean wheel(float px, float py, float amount) {
        return false;
    }

    public boolean key(Key k) {
        return false;
    }

    public void typed(char c) {
    }

    public int cursor(float px, float py) {
        return 0;
    }

    protected boolean activateKey(Key k) {
        return !k.ctrl() && !k.alt() && (k.code() == KeyEvent.VK_SPACE || k.code() == KeyEvent.VK_ENTER);
    }
}
