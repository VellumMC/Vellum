package vellum.installer.ui;

import java.awt.Desktop;
import java.net.URI;
import java.util.function.Consumer;

final class Links {
    private Links() {
    }

    static void open(String url, Consumer<String> fallback) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return;
            }
        } catch (Exception | Error ignored) {
        }
        fallback.accept("Open this address in your browser: " + url);
    }
}
