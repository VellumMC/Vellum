package vellum.installer.ui;

import java.awt.Color;
import java.util.function.Consumer;

public final class Check extends Widget {
    private String text;
    private boolean checked;
    private final Anim on;
    private Consumer<Boolean> onChange = b -> {
    };

    public Check(Scene scene, String id, String text) {
        super(scene, id);
        this.text = text;
        this.on = scene.anim(0f, 22f);
    }

    public void onChange(Consumer<Boolean> c) {
        onChange = c;
    }

    public boolean checked() {
        return checked;
    }

    public void setChecked(boolean v) {
        if (checked != v) {
            checked = v;
            on.to(v ? 1f : 0f);
            onChange.accept(v);
            scene.invalidate();
        }
    }

    public float preferredWidth() {
        return 32f + Type.width(Type.body(13f, false), text);
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        setChecked(!checked);
    }

    @Override
    public boolean key(Key k) {
        if (activateKey(k)) {
            setChecked(!checked);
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
        float s = 20f;
        float by = y + (h - s) / 2f;
        float t = on.get();
        boolean en = enabled();
        d.fill(x, by, s, s, 6f, c.background);
        if (t > 0.01f) {
            d.g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, t));
            d.gradient(x, by, s, s, 6f);
            d.check(x, by, s, c.onAccent);
            d.g.setComposite(java.awt.AlphaComposite.SrcOver);
        }
        d.stroke(x, by, s, s, 6f, Colors.over(Colors.over(c.muted, c.violet, hover.get() * 0.7f), c.violet, t), 1.5f);
        d.ring(x, by, s, s, 6f, focusAnim.get());
        d.textLeftMid(text, x + 32f, y, h, Type.body(13f, false), en ? c.text : c.muted);
        if (!en) {
            d.fill(x, by, s, s, 6f, Colors.alpha(c.panel, 0.5f));
        }
    }

    String text() {
        return text;
    }

}
