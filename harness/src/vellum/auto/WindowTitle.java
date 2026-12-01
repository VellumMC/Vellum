package vellum.auto;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WindowTitle {
    private WindowTitle() {
    }

    static final Pattern VANILLA = Pattern.compile("Minecraft\\*? (.+?)( - .*)?");

    public static String of(String title) {
        Matcher m = VANILLA.matcher(title);
        return m.matches() ? "Vellum (" + m.group(1) + ")" + (m.group(2) == null ? "" : m.group(2)) : title;
    }
}
