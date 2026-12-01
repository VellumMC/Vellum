package vellum.auto;

import java.nio.file.Path;

public record ReloadRequest(String kind, String address, String name, String type, Path profile) {
    static volatile ReloadRequest pending;

    /** Restarts the game with the mods read again and returns to the main menu. */
    public static ReloadRequest menu() {
        return new ReloadRequest("menu", null, null, null, null);
    }

    public static void request(ReloadRequest r) {
        pending = r;
    }

    public static ReloadRequest take() {
        ReloadRequest r = pending;
        pending = null;
        return r;
    }

    public static boolean waiting() {
        return pending != null;
    }
}
