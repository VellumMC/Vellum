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

    public Label(Scene scene, String id, String text, Role role) {
        super(scene, id);
        this.text = text;
        this.role = role;
    }

    public Label right() {
        right = true;
        return this;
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
        return switch (role) {
            case TITLE, HEADING, BODY -> c.text;
            case CAPTION -> c.muted;
            case GOLD, CHIP -> c.gold;
        };
    }

    @Override
    public void paint(Draw d) {
        Font f = font();
        String s = TextWrap.fitRight(text, f, w);
        float tx = right ? x + w - Type.width(f, s) : x;
        d.text(s, tx, y + (h - Type.height(f)) / 2f + Type.ascent(f), f, enabled() ? color(d.c) : d.c.muted);
    }
}
