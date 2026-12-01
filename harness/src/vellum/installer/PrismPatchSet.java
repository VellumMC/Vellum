package vellum.installer;

import java.nio.charset.StandardCharsets;
import java.util.List;

public final class PrismPatchSet {
    public record Target(String label, byte[] old, byte[] replacement, int expected, boolean required) {
        public Target {
            if (replacement.length > old.length) {
                throw new IllegalArgumentException("replacement is longer than the original for " + label);
            }
        }

        public String oldText() {
            return new String(old, StandardCharsets.ISO_8859_1);
        }

        public String newText() {
            return new String(replacement, StandardCharsets.ISO_8859_1);
        }
    }

    private PrismPatchSet() {
    }

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    public static final int CURRENT = 2;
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
                new Target("icon key", b("liteloader"), b("loadermods"), 1, false));
    }
}
