package vellum.installer.ui;

public final class TextModel {
    private final StringBuilder text = new StringBuilder();
    private int caret;
    private int anchor;

    public String text() {
        return text.toString();
    }

    public int caret() {
        return caret;
    }

    public int anchor() {
        return anchor;
    }

    public int length() {
        return text.length();
    }

    public boolean hasSelection() {
        return caret != anchor;
    }

    public int selStart() {
        return Math.min(caret, anchor);
    }

    public int selEnd() {
        return Math.max(caret, anchor);
    }

    public String selected() {
        return text.substring(selStart(), selEnd());
    }

    public void set(String value) {
        text.setLength(0);
        text.append(clean(value));
        caret = text.length();
        anchor = caret;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\r", "").replace("\n", " ").replace("\t", " ");
    }

    public void setCaret(int pos, boolean extend) {
        caret = Math.max(0, Math.min(text.length(), pos));
        if (!extend) {
            anchor = caret;
        }
    }

    public void selectAll() {
        anchor = 0;
        caret = text.length();
    }

    public void deleteSelection() {
        if (hasSelection()) {
            int s = selStart();
            text.delete(s, selEnd());
            caret = s;
            anchor = s;
        }
    }

    public void insert(String s) {
        String c = clean(s);
        if (c.isEmpty() && !hasSelection()) {
            return;
        }
        deleteSelection();
        text.insert(caret, c);
        caret += c.length();
        anchor = caret;
    }

    public void backspace(boolean word) {
        if (hasSelection()) {
            deleteSelection();
        } else if (caret > 0) {
            int to = word ? wordLeft(caret) : caret - 1;
            text.delete(to, caret);
            caret = to;
            anchor = to;
        }
    }

    public void delete(boolean word) {
        if (hasSelection()) {
            deleteSelection();
        } else if (caret < text.length()) {
            int to = word ? wordRight(caret) : caret + 1;
            text.delete(caret, to);
        }
    }

    public int wordLeft(int from) {
        int i = from;
        while (i > 0 && !Character.isLetterOrDigit(text.charAt(i - 1))) {
            i--;
        }
        while (i > 0 && Character.isLetterOrDigit(text.charAt(i - 1))) {
            i--;
        }
        return i;
    }

    public int wordRight(int from) {
        int i = from;
        while (i < text.length() && !Character.isLetterOrDigit(text.charAt(i))) {
            i++;
        }
        while (i < text.length() && Character.isLetterOrDigit(text.charAt(i))) {
            i++;
        }
        return i;
    }

    public void left(boolean extend, boolean word) {
        if (!extend && hasSelection() && !word) {
            setCaret(selStart(), false);
        } else {
            setCaret(word ? wordLeft(caret) : caret - 1, extend);
        }
    }

    public void right(boolean extend, boolean word) {
        if (!extend && hasSelection() && !word) {
            setCaret(selEnd(), false);
        } else {
            setCaret(word ? wordRight(caret) : caret + 1, extend);
        }
    }

    public void home(boolean extend) {
        setCaret(0, extend);
    }

    public void end(boolean extend) {
        setCaret(text.length(), extend);
    }

    public void selectWordAt(int pos) {
        int p = Math.max(0, Math.min(text.length(), pos));
        int s = p;
        int e = p;
        while (s > 0 && Character.isLetterOrDigit(text.charAt(s - 1))) {
            s--;
        }
        while (e < text.length() && Character.isLetterOrDigit(text.charAt(e))) {
            e++;
        }
        if (s == e) {
            if (p < text.length()) {
                e = p + 1;
            } else if (p > 0) {
                s = p - 1;
            }
        }
        anchor = s;
        caret = e;
    }

    public void copy(ClipboardAccess clip) {
        if (hasSelection()) {
            clip.set(selected());
        }
    }

    public void cut(ClipboardAccess clip) {
        if (hasSelection()) {
            clip.set(selected());
            deleteSelection();
        }
    }

    public void paste(ClipboardAccess clip) {
        String s = clip.get();
        if (s != null && !s.isEmpty()) {
            insert(s);
        }
    }
}
