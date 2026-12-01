package vellum.installer;

import java.io.IOException;

public final class PrismRunningException extends IOException {
    public PrismRunningException() {
        super("Prism is running. Close it, then press Patch Prism.");
    }
}
