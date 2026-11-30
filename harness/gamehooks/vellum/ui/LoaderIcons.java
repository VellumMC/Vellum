package vellum.ui;

import java.util.Map;

public final class LoaderIcons {
    private LoaderIcons() {
    }

    static final Map<Character, Integer> PALETTE = Map.ofEntries(
            Map.entry('g', 0xFF5B9A3C), Map.entry('G', 0xFF3F7A2A), Map.entry('d', 0xFF86602F), Map.entry('D', 0xFF5E4222),
            Map.entry('t', 0xFFD9C79A), Map.entry('T', 0xFFA8946A), Map.entry('k', 0xFF3A2F1C), Map.entry('b', 0xFF4F8FE0),
            Map.entry('p', 0xFF9A5BD6), Map.entry('r', 0xFFD65B7A), Map.entry('o', 0xFFE0A24F), Map.entry('c', 0xFFF1E6C8),
            Map.entry('i', 0xFF3B2A6B), Map.entry('s', 0xFF8C8C94), Map.entry('S', 0xFF55555C), Map.entry('w', 0xFFFFFFFF));

    static final Map<String, String[]> BITMAPS = Map.of(
            "vanilla", new String[]{"gggggggg", "gGgggGgg", "dgdddgdd", "dddDdddd", "dDdddDdd", "dddddddd", "dDdddddD", "dddDdddd"},
            "fabric", new String[]{"..TTTT..", ".TtttttT", "TtkktttT", "TtktttTT", "TtkkttTT", "TtktttTT", "TtktttTT", ".TTTTTT."},
            "quilt", new String[]{"bbbbpppp", "bwbbpwpp", "bbbbpppp", "bbbbpppp", "rrrroooo", "rwrrowoo", "rrrroooo", "rrrroooo"},
            "vellum", new String[]{".cccccc.", "cciccicc", "cciccicc", "ccciicic", "cccciicc", "ccccicic", "ccccciic", ".cccccc."},
            "forge", new String[]{"ssssssss", "sSSSSSSs", ".sSSSSs.", "..sSSs..", "..sSSs..", ".sSSSSs.", "sSSSSSSs", "ssssssss"},
            "other", new String[]{".ssssss.", "sSSSSSSs", "sSSwwSSs", "sSSSSwSs", "sSSSwwSs", "sSSSSSSs", "sSSSwSSs", ".ssssss."});

    static final int[] COLORS = {0xFFE0645C, 0xFFE0A24F, 0xFFD9D45A, 0xFF6CCB6C, 0xFF5BC7C0, 0xFF5B8FE0, 0xFF9A6BE0, 0xFFE06BB0};

    public static String normalize(String loader) {
        String l = loader == null ? "" : loader.toLowerCase(java.util.Locale.ROOT);
        return l.matches("[a-z0-9-]{1,24}") ? l : "other";
    }

    public static int[] loaderGrid(String loader) {
        String[] rows = BITMAPS.getOrDefault(normalize(loader), BITMAPS.get("other"));
        int[] out = new int[64];
        for (int j = 0; j < 8; j++) {
            for (int i = 0; i < 8; i++) {
                char c = rows[j].charAt(i);
                out[j * 8 + i] = c == '.' ? 0 : PALETTE.get(c);
            }
        }
        return out;
    }

    public static int[] packGrid(String id) {
        int h = id.hashCode() * 0x9E3779B1;
        int base = COLORS[(h >>> 20) & 7];
        int[] out = new int[64];
        java.util.Arrays.fill(out, 0xFF2B2B33);
        for (int j = 0; j < 8; j++) {
            for (int i = 0; i < 4; i++) {
                if (((h >>> ((j / 2) * 2 + i / 2)) & 1) != 0 || (i == 3 && ((h >>> (12 + j / 2)) & 1) != 0)) {
                    out[j * 8 + i] = base;
                    out[j * 8 + 7 - i] = base;
                }
            }
        }
        return out;
    }
}
