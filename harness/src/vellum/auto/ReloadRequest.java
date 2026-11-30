package vellum.auto;

import java.nio.file.Path;

public record ReloadRequest(String kind, String address, String name, String type, Path profile) {
    static volatile ReloadRequest pending;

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
