package vellum.installer;

import java.awt.Color;

public final class Palette {
    public final boolean dark;
    public final Color background;
    public final Color panel;
    public final Color raised;
    public final Color line;
    public final Color text;
    public final Color muted;
    public final Color violet;
    public final Color blue;
    public final Color gold;
    public final Color onAccent;
    public final Color success;
    public final Color error;

    private Palette(boolean dark, Color background, Color panel, Color raised, Color line, Color text, Color muted, Color violet, Color blue,
            Color gold, Color onAccent, Color success, Color error) {
        this.dark = dark;
        this.background = background;
        this.panel = panel;
        this.raised = raised;
        this.line = line;
        this.text = text;
        this.muted = muted;
        this.violet = violet;
        this.blue = blue;
        this.gold = gold;
        this.onAccent = onAccent;
        this.success = success;
        this.error = error;
    }

    public static final Palette DARK = new Palette(true, rgb(0x14131C), rgb(0x1D1B29), rgb(0x252236), rgb(0x2B2840), rgb(0xE9E7F5),
            rgb(0x9A96B3), rgb(0x8B6CFF), rgb(0x38B6FF), rgb(0xFFB94A), rgb(0x0F0E17), rgb(0x3DDC97), rgb(0xFF6B7A));
    public static final Palette LIGHT = new Palette(false, rgb(0xF6F5FB), rgb(0xFFFFFF), rgb(0xEFEDF8), rgb(0xDAD6EC), rgb(0x1B1830),
            rgb(0x5E5A78), rgb(0x8B6CFF), rgb(0x38B6FF), rgb(0xFFB94A), rgb(0x0F0E17), rgb(0x1B8F5A), rgb(0xC62F45));

    static Color rgb(int v) {
        return new Color(v);
    }

    public static Palette of(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    public static Color mix(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    public static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }
}
