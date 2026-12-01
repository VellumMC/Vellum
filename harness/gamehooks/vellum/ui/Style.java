package vellum.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The colours and shapes the Vellum screens share with the title screen folder. */
final class Style {
    private Style() {
    }

    static final int BODY = 0xF21C1630;
    static final int DEEP = 0xFF120E22;
    static final int EDGE = 0xFF967AFF;
    static final int ROW = 0xFF2A2248;
    static final int ROW_HOVER = 0xFF3F3175;
    static final int ROW_PICKED = 0xFF5A40C8;
    static final int PICKED_FACE = 0xFF5A40C8;
    static final int GOLD = 0xFFF2B84B;
    static final int GREY = 0xFFAAA4BE;
    static final int WHITE = 0xFFFFFFFF;

    /** A panel with a one pixel edge. */
    static void card(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1, y1, EDGE);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, BODY);
    }

    /** A strip across the screen with an edge on the side that faces the content. */
    static void bar(GuiGraphicsExtractor g, int width, int y0, int y1, boolean edgeBelow) {
        g.fill(0, y0, width, y1, BODY);
        g.fill(0, edgeBelow ? y1 - 1 : y0, width, edgeBelow ? y1 : y0 + 1, EDGE);
    }

    /** A small label; returns the x after it. */
    static int chip(GuiGraphicsExtractor g, String text, int x, int y, int color) {
        Font font = Minecraft.getInstance().font;
        int w = font.width(text) + 8;
        g.fill(x, y, x + w, y + 12, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + 11, ROW);
        g.fill(x + 1, y + 1, x + 3, y + 11, color);
        g.text(font, text, x + 5, y + 2, WHITE);
        return x + w + 4;
    }

    static String count(long n) {
        if (n >= 1_000_000) {
            return String.format("%.1fM", n / 1_000_000.0);
        }
        return n >= 1000 ? String.format("%.1fk", n / 1000.0) : Long.toString(n);
    }
}
