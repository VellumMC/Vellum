package vellum.installer;

import java.io.IOException;

public final class PrismRunningException extends IOException {
    public PrismRunningException() {
        this("Patch Prism");
    }

    public PrismRunningException(String action) {
        super("Prism is running. Close it, then press " + action + ".");
    }
}
