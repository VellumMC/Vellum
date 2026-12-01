package vellum.auto;

import java.nio.file.Path;
import java.util.function.Function;

public record ReloadRequest(String kind, String address, String name, String type, Path profile) {
    static volatile ReloadRequest pending;
    static volatile Function<Path, String> checker = profile -> null;

    public static void checkWith(Function<Path, String> check) {
        checker = check;
    }

    /** Why the mods of a profile (null for the current one) cannot load, or null; asked before the game stops. */
    public static String check(Path profile) {
        return checker.apply(profile);
    }

    /** Restarts the game with the mods read again and returns to the main menu. */
    public static ReloadRequest menu() {
        return new ReloadRequest("menu", null, null, null, null);
    }

    /** Reloads with the mods of a pack folder added to the mods folder, or with no pack when the profile is null. */
    public static ReloadRequest pack(Path profile) {
        return new ReloadRequest("pack", null, null, null, profile);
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
