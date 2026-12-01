package vellum.auto;

/** The notice a reload leaves behind when it had to go back to the previous mods. */
public final class Revert {
    private Revert() {
    }

    static volatile String text;

    public static void set(String message) {
        text = message;
    }

    public static boolean pending() {
        return text != null;
    }

    public static String take() {
        String t = text;
        text = null;
        return t;
    }
}
