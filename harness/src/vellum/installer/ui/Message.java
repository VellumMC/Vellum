package vellum.installer.ui;

import java.awt.Color;
import java.awt.Font;
import java.util.List;

public final class Message extends Widget {
    public enum Kind {
        NONE, SUCCESS, ERROR
    }

    public static final int MAX_LINES = 3;

    private Kind kind = Kind.NONE;
    private String title = "";
    private String body = "";
    private final Anim fade;
    private List<String> lines = List.of();
    private float wrappedFor = -1;

    public Message(Scene scene, String id) {
        super(scene, id);
        this.fade = scene.anim(0f, 12f);
        this.visible = false;
    }

    public Kind kind() {
        return kind;
    }

    public String title() {
        return title;
    }

    public void show(Kind k, String heading, String text) {
        kind = k;
        title = heading;
        body = text;
        wrappedFor = -1;
        visible = k != Kind.NONE;
        fade.snap(0f);
        fade.to(1f);
        scene.relayout();
        scene.invalidate();
    }

    public void hide() {
        kind = Kind.NONE;
        visible = false;
        fade.snap(0f);
        scene.relayout();
        scene.invalidate();
    }

    private Font bodyFont() {
        return Type.body(12f, false);
    }

    public List<String> lines() {
        float width = w - 62f;
        if (wrappedFor != width) {
            wrappedFor = width;
            lines = TextWrap.lines(body, bodyFont(), Math.max(40f, width));
        }
        return lines;
    }

    public static float heightFor(int lines) {
        return 18f + 22f + Math.min(MAX_LINES, lines) * 17f + 8f;
    }

    public float preferredHeight(float width) {
        float save = w;
        w = width;
        int n = lines().size();
        w = save;
        wrappedFor = -1;
        return heightFor(n);
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float t = fade.get();
        if (kind == Kind.NONE || t <= 0.005f) {
            return;
        }
        Color accent = kind == Kind.SUCCESS ? c.success : c.error;
        float dy = (1f - t) * 8f;
        d.g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, t));
        d.fill(x, y + dy, w, h, 14, Colors.over(c.panel, accent, c.dark ? 0.13f : 0.09f));
        d.stroke(x, y + dy, w, h, 14, Colors.alpha(accent, 0.45f), 1f);
        float cx = x + 30;
        float cy = y + dy + 31;
        d.dot(cx, cy, 11, Colors.alpha(accent, 0.2f));
        d.ringDot(cx, cy, 11, accent, 1.6f);
        if (kind == Kind.SUCCESS) {
            d.check(cx - 10, cy - 10, 20, accent);
        } else {
            d.line(cx, cy - 5, cx, cy + 1.5f, accent, 2f);
            d.dot(cx, cy + 5.5f, 1.2f, accent);
        }
        var oldClip = d.g.getClip();
        d.g.clip(Draw.round(x, y + dy, w, h, 14));
        d.text(title, x + 54, y + dy + 14 + Type.ascent(Type.body(14f, true)), Type.body(14f, true), accent);
        List<String> ls = lines();
        Font f = bodyFont();
        float ly = y + dy + 40;
        int shown = Math.min(MAX_LINES, ls.size());
        for (int i = 0; i < shown; i++) {
            String s = ls.get(i);
            if (i == shown - 1 && ls.size() > shown) {
                s = TextWrap.fitRight(s + " ...", f, w - 62f);
            }
            d.text(s, x + 54, ly + Type.ascent(f), f, c.text);
            ly += 17;
        }
        d.g.setClip(oldClip);
        d.g.setComposite(java.awt.AlphaComposite.SrcOver);
    }
}
