package vellum.installer.ui;

public interface ClipboardAccess {
    String get();

    void set(String text);

    static ClipboardAccess memory() {
        return new ClipboardAccess() {
            private String held = "";

            public String get() {
                return held;
            }

            public void set(String text) {
                held = text;
            }
        };
    }
}
