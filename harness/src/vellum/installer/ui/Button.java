package vellum.installer.ui;

import java.awt.Color;
import java.awt.Font;

public final class Button extends Widget {
    public enum Style {
        PRIMARY, FLAT, LINK
    }

    private String text;
    private final Style style;
    private Runnable action = () -> {
    };

    public Button(Scene scene, String id, String text, Style style) {
        super(scene, id);
        this.text = text;
        this.style = style;
    }

    public void onClick(Runnable r) {
        action = r;
    }

    public String text() {
        return text;
    }

    public void setText(String t) {
        text = t;
        scene.invalidate();
    }

    public Style style() {
        return style;
    }

    public Font font() {
        return Type.body(style == Style.PRIMARY ? 15f : 13f, style == Style.PRIMARY);
    }

    public float preferredWidth() {
        return Type.width(font(), text) + (style == Style.LINK ? 8f : style == Style.PRIMARY ? 56f : 36f);
    }

    public float preferredHeight() {
        return style == Style.LINK ? 26f : style == Style.PRIMARY ? 44f : 36f;
    }

    @Override
    public boolean focusable() {
        return true;
    }

    public void click() {
        if (enabled() && visible) {
            action.run();
        }
    }

    @Override
    public void mouseUp(float px, float py) {
        if (contains(px, py)) {
            click();
        }
    }

    @Override
    public boolean key(Key k) {
        if (activateKey(k)) {
            click();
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
        float hv = hover.get();
        float pr = press.get();
        boolean on = enabled();
        float arc = style == Style.LINK ? 6f : h / 2f;
        Color fg;
        if (style == Style.PRIMARY) {
            if (on) {
                d.glow(x + 3, y + 5, w - 6, h - 6, arc, c.violet, 12 + 6 * hv, (c.dark ? 0.40f : 0.34f) * (0.55f + 0.45f * hv));
                d.gradient(x, y, w, h, arc);
                if (hv > 0.01f) {
                    d.fill(x, y, w, h, arc, Colors.alpha(Color.WHITE, 0.16f * hv));
                }
                if (pr > 0.01f) {
                    d.fill(x, y, w, h, arc, Colors.alpha(Color.BLACK, 0.18f * pr));
                }
                fg = c.onAccent;
            } else {
                d.fill(x, y, w, h, arc, c.line);
                fg = c.muted;
            }
        } else if (style == Style.FLAT) {
            Color base = Colors.over(c.raised, c.violet, 0.20f * hv + 0.12f * pr);
            d.fill(x, y, w, h, arc, base);
            d.stroke(x, y, w, h, arc, Colors.over(c.line, c.violet, 0.65f * hv), 1f);
            fg = on ? c.text : c.muted;
        } else {
            fg = on ? Colors.over(c.violet, c.blue, hv) : c.muted;
        }
        d.ring(x, y, w, h, arc, focusAnim.get());
        Font f = font();
        d.textMid(text, x, y + pr, w, h, f, fg);
        if (style == Style.LINK) {
            float tw = Type.width(f, text);
            float ty = y + (h - Type.height(f)) / 2f + Type.ascent(f) + 2f;
            d.line(x + (w - tw) / 2f, ty, x + (w + tw) / 2f, ty, Colors.alpha(fg, 0.7f), 1f);
        }
    }

}
