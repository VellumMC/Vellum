package vellum.installer.ui;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public final class Type {
    public static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static Font display;
    private static boolean tried;
    private static final Map<String, Font> CACHE = new HashMap<>();

    private Type() {
    }

    public static synchronized boolean hasDisplay() {
        load();
        return display != null;
    }

    private static void load() {
        if (tried) {
            return;
        }
        tried = true;
        try (InputStream in = Type.class.getResourceAsStream("/fonts/JockeyOne-Regular.ttf")) {
            if (in != null) {
                display = Font.createFont(Font.TRUETYPE_FONT, in);
            }
        } catch (Exception | Error e) {
            display = null;
        }
    }

    public static synchronized Font display(float size) {
        load();
        return CACHE.computeIfAbsent("d" + size, k -> display != null ? display.deriveFont(Font.PLAIN, size)
                : new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size));
    }

    public static synchronized Font body(float size, boolean bold) {
        return CACHE.computeIfAbsent((bold ? "b" : "p") + size, k -> new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size));
    }

    public static synchronized Font mono(float size) {
        return CACHE.computeIfAbsent("m" + size, k -> new Font(Font.MONOSPACED, Font.PLAIN, 1).deriveFont(size));
    }

    public static float width(Font f, String s) {
        return s.isEmpty() ? 0f : (float) f.getStringBounds(s, FRC).getWidth();
    }

    public static float ascent(Font f) {
        return f.getLineMetrics("Hg", FRC).getAscent();
    }

    public static float height(Font f) {
        java.awt.font.LineMetrics m = f.getLineMetrics("Hg", FRC);
        return m.getAscent() + m.getDescent() + m.getLeading();
    }
}
