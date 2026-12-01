package vellum.installer.ui;

import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

public final class TextWrap {
    private TextWrap() {
    }

    public static List<String> lines(String text, Font font, float width) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\\R", -1)) {
            if (para.isEmpty()) {
                out.add("");
                continue;
            }
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String trial = line.isEmpty() ? word : line + " " + word;
                if (Type.width(font, trial) <= width) {
                    line.setLength(0);
                    line.append(trial);
                    continue;
                }
                if (!line.isEmpty()) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                line.append(word);
                while (Type.width(font, line.toString()) > width && line.length() > 1) {
                    int cut = fit(line.toString(), font, width);
                    int slash = Math.max(line.lastIndexOf("/", cut - 1), line.lastIndexOf("\\", cut - 1));
                    if (cut < line.length() && slash >= 1) {
                        cut = slash + 1;
                    }
                    out.add(line.substring(0, cut));
                    line.delete(0, cut);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    private static int fit(String s, Font font, float width) {
        int lo = 1;
        int hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (Type.width(font, s.substring(0, mid)) <= width) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return Math.max(1, lo);
    }

    public static String fitLeft(String s, Font font, float width) {
        if (Type.width(font, s) <= width) {
            return s;
        }
        String ell = "...";
        int start = 1;
        while (start < s.length() && Type.width(font, ell + s.substring(start)) > width) {
            start++;
        }
        return ell + s.substring(Math.min(start, s.length()));
    }

    public static String fitRight(String s, Font font, float width) {
        if (Type.width(font, s) <= width) {
            return s;
        }
        int end = s.length() - 1;
        while (end > 0 && Type.width(font, s.substring(0, end) + "...") > width) {
            end--;
        }
        return s.substring(0, Math.max(0, end)) + "...";
    }
}
