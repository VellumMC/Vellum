package vellum.installer;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class PrismPatchSet {
    public record Target(String label, byte[] old, byte[] replacement, int expected, boolean required, boolean wide) {
        public Target {
            if (replacement.length > old.length) {
                throw new IllegalArgumentException("replacement is longer than the original for " + label);
            }
            if (wide && (old.length % 2 != 0 || replacement.length % 2 != 0)) {
                throw new IllegalArgumentException("a UTF-16 literal needs an even length for " + label);
            }
        }

        public Target(String label, byte[] old, byte[] replacement, int expected, boolean required) {
            this(label, old, replacement, expected, required, false);
        }

        public String oldText() {
            return new String(old, wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
        }

        public String newText() {
            return new String(replacement, wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
        }
    }

    private PrismPatchSet() {
    }

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    public static final int CURRENT = 4;
    public static final String UID_PATTERN = "[a-zA-Z0-9-_]+(?:\\.[a-zA-Z0-9-_]+)*";
    public static final String UID_PATTERN_PATCHED = "[\\w/-]+(?:\\.[\\w/-]+)*(?:)(?:)(?:)()";
    public static final String SITE_UID = "//vellummc.github.io/m";

    public static List<Target> legacy() {
        return List.of(
                new Target("component uid", b("com.mumfrey.liteloader"), b("net.vellum"), 1, true),
                new Target("display name", b("LiteLoader"), b("Vellum"), 1, true),
                new Target("icon key", b("liteloader"), b("loadermods"), 1, false));
    }

    public static List<Target> standard() {
        return List.of(
                new Target("component uid", b("com.mumfrey.liteloader"), b(SITE_UID), 1, true),
                new Target("display name", b("LiteLoader"), b("Vellum"), 1, true),
                new Target("icon key", b("liteloader"), b("loadermods"), 1, false),
                new Target("uid validation pattern", w(UID_PATTERN), w(UID_PATTERN_PATCHED), 1, false, true));
    }

    static byte[] w(String s) {
        return s.getBytes(StandardCharsets.UTF_16LE);
    }
}
