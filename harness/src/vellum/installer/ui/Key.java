package vellum.installer.ui;

import java.awt.event.KeyEvent;

public record Key(int code, char ch, boolean shift, boolean ctrl, boolean alt) {
    public static Key of(int code) {
        return new Key(code, KeyEvent.CHAR_UNDEFINED, false, false, false);
    }

    public static Key shift(int code) {
        return new Key(code, KeyEvent.CHAR_UNDEFINED, true, false, false);
    }

    public static Key ctrl(int code) {
        return new Key(code, KeyEvent.CHAR_UNDEFINED, false, true, false);
    }

    public Key withShift() {
        return new Key(code, ch, true, ctrl, alt);
    }
}
