package vellum.hooks;

import java.util.ArrayList;
import java.util.List;

public final class ReloadLayout {
    private ReloadLayout() {
    }

    public static final int BACKGROUND = 0xFF0B0D12;
    static final int TITLE = 0xFFE8EAF0;
    static final int TRACK = 0xFF252935;
    static final int FILL = 0xFF6EA8FE;
    static final int STATUS = 0xFF9AA3B5;
    static final int PERCENT = 0xFF6B7385;

    static final String CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .:%-/,()+'";
    static final String[] GLYPHS = {
        "01110,10001,10001,11111,10001,10001,10001", "11110,10001,10001,11110,10001,10001,11110",
        "01110,10001,10000,10000,10000,10001,01110", "11110,10001,10001,10001,10001,10001,11110",
        "11111,10000,10000,11110,10000,10000,11111", "11111,10000,10000,11110,10000,10000,10000",
        "01110,10001,10000,10111,10001,10001,01111", "10001,10001,10001,11111,10001,10001,10001",
        "01110,00100,00100,00100,00100,00100,01110", "00111,00010,00010,00010,00010,10010,01100",
        "10001,10010,10100,11000,10100,10010,10001", "10000,10000,10000,10000,10000,10000,11111",
        "10001,11011,10101,10101,10001,10001,10001", "10001,11001,10101,10011,10001,10001,10001",
        "01110,10001,10001,10001,10001,10001,01110", "11110,10001,10001,11110,10000,10000,10000",
        "01110,10001,10001,10001,10101,10010,01101", "11110,10001,10001,11110,10100,10010,10001",
        "01111,10000,10000,01110,00001,00001,11110", "11111,00100,00100,00100,00100,00100,00100",
        "10001,10001,10001,10001,10001,10001,01110", "10001,10001,10001,10001,10001,01010,00100",
        "10001,10001,10001,10101,10101,11011,10001", "10001,10001,01010,00100,01010,10001,10001",
        "10001,10001,01010,00100,00100,00100,00100", "11111,00001,00010,00100,01000,10000,11111",
        "01110,10001,10011,10101,11001,10001,01110", "00100,01100,00100,00100,00100,00100,01110",
        "01110,10001,00001,00010,00100,01000,11111", "11110,00001,00001,01110,00001,00001,11110",
        "00010,00110,01010,10010,11111,00010,00010", "11111,10000,11110,00001,00001,10001,01110",
        "00110,01000,10000,11110,10001,10001,01110", "11111,00001,00010,00100,01000,01000,01000",
        "01110,10001,10001,01110,10001,10001,01110", "01110,10001,10001,01111,00001,00010,01100",
        "00000,00000,00000,00000,00000,00000,00000", "00000,00000,00000,00000,00000,01100,01100",
        "00000,01100,01100,00000,01100,01100,00000", "11001,11010,00010,00100,01000,01011,10011",
        "00000,00000,00000,11111,00000,00000,00000", "00001,00010,00010,00100,01000,01000,10000",
        "00000,00000,00000,00000,01100,00100,01000", "00010,00100,01000,01000,01000,00100,00010",
        "01000,00100,00010,00010,00010,00100,01000", "00000,00100,00100,11111,00100,00100,00000",
        "00100,00100,01000,00000,00000,00000,00000"
    };

    public static int guiScale(int width, int height, int option) {
        int s = 1;
        while (width / (s + 1) >= 320 && height / (s + 1) >= 240) {
            s++;
        }
        return option > 0 ? Math.min(option, s) : s;
    }

    public static int[] rects(int w, int h, float progress, String status) {
        List<int[]> out = new ArrayList<>();
        out.add(new int[]{0, 0, w, h, BACKGROUND});
        int barW = Math.max(60, w / 2);
        int barH = 3;
        int x0 = (w - barW) / 2;
        int y0 = h * 11 / 20;
        text(out, "RELOADING", w / 2, y0 - 44, 4, TITLE);
        out.add(new int[]{x0, y0, barW, barH, TRACK});
        int filled = Math.round(barW * Math.max(0f, Math.min(1f, progress)));
        if (filled > 0) {
            out.add(new int[]{x0, y0, filled, barH, FILL});
        }
        text(out, status == null ? "" : status, w / 2, y0 + 12, 2, STATUS);
        text(out, Math.round(progress * 100) + "%", w / 2, y0 + 34, 1, PERCENT);
        int[] flat = new int[out.size() * 5];
        for (int i = 0; i < out.size(); i++) {
            System.arraycopy(out.get(i), 0, flat, i * 5, 5);
        }
        return flat;
    }

    static void text(List<int[]> out, String s, int cx, int y, int px, int color) {
        String t = s.toUpperCase();
        int adv = 6 * px;
        int x = cx - (t.length() * adv - px) / 2;
        for (int i = 0; i < t.length(); i++) {
            int g = CHARS.indexOf(t.charAt(i));
            if (g >= 0) {
                String[] rows = GLYPHS[g].split(",");
                for (int row = 0; row < 7; row++) {
                    int col = 0;
                    while (col < 5) {
                        if (rows[row].charAt(col) == '1') {
                            int start = col;
                            while (col < 5 && rows[row].charAt(col) == '1') {
                                col++;
                            }
                            out.add(new int[]{x + start * px, y + row * px, (col - start) * px, px, color});
                        } else {
                            col++;
                        }
                    }
                }
            }
            x += adv;
        }
    }
}
