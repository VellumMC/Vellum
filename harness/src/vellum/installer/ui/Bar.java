package vellum.installer.ui;

import java.awt.geom.Rectangle2D;

public final class Bar extends Widget {
    private final Anim value;
    private String text = "";
    private boolean busy;

    public Bar(Scene scene, String id) {
        super(scene, id);
        this.value = scene.anim(0f, 10f);
    }

    public void set(float v, String t) {
        value.to(Math.max(0f, Math.min(1f, v)));
        text = t;
        scene.invalidate();
    }

    public void reset() {
        value.snap(0f);
        text = "";
        busy = false;
        scene.setContinuous(false);
        scene.invalidate();
    }

    public void setBusy(boolean b) {
        busy = b;
        scene.setContinuous(b);
    }

    public boolean busy() {
        return busy;
    }

    public float value() {
        return value.target();
    }

    public String text() {
        return text;
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float arc = h / 2f;
        d.fill(x, y, w, h, arc, c.background);
        d.stroke(x, y, w, h, arc, c.line, 1f);
        float v = value.get();
        float pad = 3f;
        float fw = Math.max(h - pad * 2, (w - pad * 2) * v);
        boolean any = v > 0.001f;
        var barShape = Draw.round(x + pad, y + pad, fw, h - pad * 2, (h - pad * 2) / 2f);
        if (any) {
            d.glow(x + pad, y + pad, fw, h - pad * 2, (h - pad * 2) / 2f, c.violet, 8, c.dark ? 0.28f : 0.2f);
            d.gradient(barShape, x + pad, fw);
            if (busy) {
                var old = d.g.getClip();
                d.g.clip(barShape);
                float phase = (scene.time() % 1400) / 1400f;
                float bx = x + pad - 90 + (fw + 180) * phase;
                d.g.setPaint(new java.awt.GradientPaint(bx, 0, Colors.alpha(java.awt.Color.WHITE, 0f), bx + 45, 0,
                        Colors.alpha(java.awt.Color.WHITE, 0.38f)));
                d.g.fill(new Rectangle2D.Float(bx, y, 45, h));
                d.g.setPaint(new java.awt.GradientPaint(bx + 45, 0, Colors.alpha(java.awt.Color.WHITE, 0.38f), bx + 90, 0,
                        Colors.alpha(java.awt.Color.WHITE, 0f)));
                d.g.fill(new Rectangle2D.Float(bx + 45, y, 45, h));
                d.g.setClip(old);
            }
        }
        if (!text.isEmpty()) {
            var f = Type.body(12f, true);
            d.textMid(text, x, y, w, h, f, c.muted);
            if (any) {
                var old = d.g.getClip();
                d.g.clip(barShape);
                d.textMid(text, x, y, w, h, f, c.onAccent);
                d.g.setClip(old);
            }
        }
    }
}
