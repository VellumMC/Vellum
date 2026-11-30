package vellum.auto;

import java.util.ArrayList;
import java.util.List;

public final class Lifecycle {
    private Lifecycle() {
    }

    static final List<AutoCloseable> CLOSEABLES = new ArrayList<>();

    public static synchronized void register(AutoCloseable c) {
        CLOSEABLES.add(c);
    }

    public static synchronized void closeAll() {
        for (AutoCloseable c : CLOSEABLES) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
        CLOSEABLES.clear();
    }
}
