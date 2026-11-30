package vellum.installer.ui;

import java.awt.Color;
import vellum.installer.Palette;

public final class Colors {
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

    private Colors(Palette a, Palette b, float t) {
        dark = t < 0.5f ? a.dark : b.dark;
        background = Palette.mix(a.background, b.background, t);
        panel = Palette.mix(a.panel, b.panel, t);
        raised = Palette.mix(a.raised, b.raised, t);
        line = Palette.mix(a.line, b.line, t);
        text = Palette.mix(a.text, b.text, t);
        muted = Palette.mix(a.muted, b.muted, t);
        violet = Palette.mix(a.violet, b.violet, t);
        blue = Palette.mix(a.blue, b.blue, t);
        gold = Palette.mix(a.gold, b.gold, t);
        onAccent = Palette.mix(a.onAccent, b.onAccent, t);
        success = Palette.mix(a.success, b.success, t);
        error = Palette.mix(a.error, b.error, t);
    }

    public static Colors of(Palette a, Palette b, float t) {
        return new Colors(a, b, Math.max(0f, Math.min(1f, t)));
    }

    public static Colors of(Palette p) {
        return new Colors(p, p, 1f);
    }

    public static Color alpha(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, Math.round(a * 255))));
    }

    public static Color over(Color base, Color tint, float amount) {
        return Palette.mix(base, tint, amount);
    }
}
