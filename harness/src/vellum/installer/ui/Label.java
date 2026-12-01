package vellum.installer.ui;

import java.awt.Color;
import java.awt.Font;

public final class Label extends Widget {
    public enum Role {
        TITLE, HEADING, BODY, CAPTION, GOLD, CHIP
    }

    private String text;
    private final Role role;
    private boolean right;
    private int tone;
    private int maxLines = 1;

    public Label(Scene scene, String id, String text, Role role) {
        super(scene, id);
        this.text = text;
        this.role = role;
    }

    public Label right() {
        right = true;
        return this;
    }

    public Label lines(int n) {
        maxLines = n;
        return this;
    }

    public void tone(int t) {
        if (tone != t) {
            tone = t;
            scene.invalidate();
        }
    }

    public int tone() {
        return tone;
    }

    public java.util.List<String> wrapped() {
        return TextWrap.lines(text, font(), Math.max(20f, w));
    }

    public String text() {
        return text;
    }

    public void setText(String t) {
        if (!t.equals(text)) {
            text = t;
            scene.invalidate();
        }
    }

    public Font font() {
        return switch (role) {
            case TITLE -> Type.display(32f);
            case HEADING -> Type.display(19f);
            case BODY -> Type.body(13f, false);
            case CAPTION -> Type.body(12f, false);
            case GOLD, CHIP -> Type.body(13f, true);
        };
    }

    public float preferredWidth() {
        return Type.width(font(), text);
    }

    public float preferredHeight() {
        return Type.height(font());
    }

    private Color color(Colors c) {
        if (tone == 1) {
            return c.success;
        }
        if (tone == 2) {
            return c.error;
        }
        if (tone == 3) {
            return c.gold;
        }
        return switch (role) {
            case TITLE, HEADING, BODY -> c.text;
            case CAPTION -> c.muted;
            case GOLD, CHIP -> c.gold;
        };
    }

    @Override
    public void paint(Draw d) {
        Font f = font();
        if (maxLines > 1) {
            java.util.List<String> ls = wrapped();
            float lh = Type.height(f) + 2f;
            for (int i = 0; i < Math.min(maxLines, ls.size()); i++) {
                String line = ls.get(i);
                if (i == maxLines - 1 && ls.size() > maxLines) {
                    line = TextWrap.fitRight(line + " ...", f, w);
                }
                d.text(line, x, y + i * lh + Type.ascent(f), f, enabled() ? color(d.c) : d.c.muted);
            }
            return;
        }
        String s = TextWrap.fitRight(text, f, w);
        float tx = right ? x + w - Type.width(f, s) : x;
        d.text(s, tx, y + (h - Type.height(f)) / 2f + Type.ascent(f), f, enabled() ? color(d.c) : d.c.muted);
    }
}
