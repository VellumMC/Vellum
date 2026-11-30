package vellum.installer;

import java.awt.Font;
import java.io.InputStream;

final class Fonts {
    private static Font display;
    private static boolean tried;

    private Fonts() {
    }

    static synchronized Font display(float size) {
        if (!tried) {
            tried = true;
            try (InputStream in = Fonts.class.getResourceAsStream("/fonts/JockeyOne-Regular.ttf")) {
                if (in != null) {
                    display = Font.createFont(Font.TRUETYPE_FONT, in);
                }
            } catch (Exception | Error e) {
                display = null;
            }
        }
        return display != null ? display.deriveFont(Font.PLAIN, size) : new Font(Font.SANS_SERIF, Font.BOLD, Math.round(size));
    }

    static boolean hasDisplay() {
        display(10f);
        return display != null;
    }

    static Font body(float size, boolean bold) {
        return new Font(Font.SANS_SERIF, bold ? Font.BOLD : Font.PLAIN, Math.round(size));
    }
}
