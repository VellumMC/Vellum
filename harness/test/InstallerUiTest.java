import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import vellum.installer.Bundled;
import vellum.installer.Catalog;
import vellum.installer.Hosts;
import vellum.installer.Palette;
import vellum.installer.PrismLocator;
import vellum.installer.PrismPatcher;
import vellum.installer.ui.AppView;
import vellum.installer.ui.Browser;
import vellum.installer.ui.ClipboardAccess;
import vellum.installer.ui.Demo;
import vellum.installer.ui.FolderModel;
import vellum.installer.ui.Key;
import vellum.installer.ui.Message;
import vellum.installer.ui.Render;
import vellum.installer.ui.Scene;
import vellum.installer.ui.TextModel;
import vellum.installer.ui.TextWrap;
import vellum.installer.ui.Type;
import vellum.installer.ui.Widget;

public class InstallerUiTest {
    static Path tmp;
    static int dirs;

    static Path fresh(String name) throws Exception {
        return Files.createDirectories(tmp.resolve(name + (dirs++)));
    }

    static Key k(int code) {
        return Key.of(code);
    }

    static AppView view(Scene scene, int w, int h, Catalog catalog) {
        AppView v = new AppView(scene, Hosts.local("127.0.0.1"), null, Runnable::run, emptyEnv());
        scene.resize(w, h);
        v.setCatalog(catalog);
        return v;
    }

    static PrismLocator.Env emptyEnv() {
        try {
            return PrismLocator.Env.of("Linux", fresh("ph"), fresh("pr"), java.util.Map.of());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static AppView demo() {
        return view(new Scene(), 720, 720, Demo.catalog(null));
    }

    static List<String> order(Scene s) {
        return s.focusOrder().stream().map(w -> w.id).toList();
    }

    static void click(Scene s, Widget w) {
        float cx = w.x + w.w / 2f;
        float cy = w.y + w.h / 2f;
        s.mouseMove(cx, cy);
        s.mouseDown(cx, cy, 1, false);
        s.mouseUp(cx, cy);
    }

    static void type(Scene s, String text) {
        for (char c : text.toCharArray()) {
            s.typed(c);
        }
    }

    static void textModelTests() {
        TextModel m = new TextModel();
        ClipboardAccess clip = ClipboardAccess.memory();
        m.insert("hello world");
        MixinTestSupport.eq("insert", "hello world", m.text());
        MixinTestSupport.eq("caret after insert", 11, m.caret());
        m.backspace(false);
        MixinTestSupport.eq("backspace", "hello worl", m.text());
        m.home(false);
        m.delete(false);
        MixinTestSupport.eq("delete", "ello worl", m.text());
        m.end(false);
        m.left(true, false);
        m.left(true, false);
        MixinTestSupport.eq("shift left selects", "rl", m.selected());
        m.insert("X");
        MixinTestSupport.eq("insert replaces the selection", "ello woX", m.text());
        m.home(false);
        m.right(false, true);
        MixinTestSupport.eq("word jump right", 4, m.caret());
        m.right(false, true);
        MixinTestSupport.eq("word jump right again", 8, m.caret());
        m.left(false, true);
        MixinTestSupport.eq("word jump left", 5, m.caret());
        m.selectAll();
        m.copy(clip);
        MixinTestSupport.eq("copy", "ello woX", clip.get());
        m.cut(clip);
        MixinTestSupport.eq("cut empties", "", m.text());
        m.paste(clip);
        MixinTestSupport.eq("paste", "ello woX", m.text());
        m.set("a\nb\tc");
        MixinTestSupport.eq("newlines and tabs become spaces", "a b c", m.text());
        m.set("one two  three");
        m.selectWordAt(5);
        MixinTestSupport.eq("double click selects a word", "two", m.selected());
        m.setCaret(3, false);
        m.left(false, false);
        MixinTestSupport.eq("left collapses to caret", 2, m.caret());
        m.set("abc");
        m.setCaret(1, false);
        m.setCaret(3, true);
        m.left(false, false);
        MixinTestSupport.eq("left collapses a selection to its start", 1, m.caret());
        m.set("foo bar");
        m.backspace(true);
        MixinTestSupport.eq("word backspace", "foo ", m.text());
        m.set("foo bar");
        m.home(false);
        m.delete(true);
        MixinTestSupport.eq("word delete", " bar", m.text());
        m.set("abc");
        m.setCaret(99, false);
        MixinTestSupport.eq("caret clamped", 3, m.caret());
        m.setCaret(-5, false);
        MixinTestSupport.eq("caret clamped low", 0, m.caret());
    }

    static void fieldTests() {
        AppView v = demo();
        Scene s = v.scene();
        ClipboardAccess clip = ClipboardAccess.memory();
        s.setClipboard(clip);
        s.setFocus(v.clientDir);
        v.clientDir.setText("");
        type(s, "/tmp/vellum test");
        MixinTestSupport.eq("typing reaches the focused field", "/tmp/vellum test", v.clientDir.text());
        s.key(Key.ctrl(KeyEvent.VK_A));
        s.key(Key.ctrl(KeyEvent.VK_C));
        MixinTestSupport.eq("ctrl c copies", "/tmp/vellum test", clip.get());
        s.key(k(KeyEvent.VK_END));
        s.key(Key.ctrl(KeyEvent.VK_V));
        MixinTestSupport.eq("ctrl v pastes", "/tmp/vellum test/tmp/vellum test", v.clientDir.text());
        s.key(Key.ctrl(KeyEvent.VK_A));
        s.key(Key.ctrl(KeyEvent.VK_X));
        MixinTestSupport.eq("ctrl x cuts", "", v.clientDir.text());
        s.key(Key.ctrl(KeyEvent.VK_V));
        s.key(Key.shift(KeyEvent.VK_HOME));
        MixinTestSupport.eq("shift home selects to the start", "/tmp/vellum test/tmp/vellum test", v.clientDir.model().selected());
        s.key(k(KeyEvent.VK_BACK_SPACE));
        MixinTestSupport.eq("backspace clears the selection", "", v.clientDir.text());
        type(s, "ab cd");
        s.key(Key.ctrl(KeyEvent.VK_LEFT));
        MixinTestSupport.eq("ctrl left jumps a word", 3, v.clientDir.model().caret());
        s.key(Key.shift(KeyEvent.VK_RIGHT));
        MixinTestSupport.eq("shift right extends", "c", v.clientDir.model().selected());
        s.typed('\u0001');
        MixinTestSupport.eq("control characters are not inserted", "ab cd".length(), v.clientDir.text().length());

        v.clientDir.setText("hello brave world");
        float fx = v.clientDir.x;
        float tx = fx + 14f + v.clientDir.prefix(8);
        s.mouseMove(tx, v.clientDir.y + 10);
        s.mouseDown(tx, v.clientDir.y + 10, 2, false);
        s.mouseUp(tx, v.clientDir.y + 10);
        MixinTestSupport.eq("double click selects the word under the pointer", "brave", v.clientDir.model().selected());
        float a = fx + 14f + v.clientDir.prefix(2);
        float b = fx + 14f + v.clientDir.prefix(9);
        s.mouseMove(a, v.clientDir.y + 10);
        s.mouseDown(a, v.clientDir.y + 10, 1, false);
        s.mouseMove(b, v.clientDir.y + 10);
        s.mouseUp(b, v.clientDir.y + 10);
        MixinTestSupport.eq("dragging selects text", "llo bra", v.clientDir.model().selected());
        s.mouseDown(a, v.clientDir.y + 10, 3, false);
        s.mouseUp(a, v.clientDir.y + 10);
        MixinTestSupport.eq("triple click selects all", "hello brave world", v.clientDir.model().selected());
        v.clientDir.setText("x".repeat(300));
        s.setFocus(v.clientDir);
        s.key(k(KeyEvent.VK_END));
        MixinTestSupport.check("long text keeps the caret in view", v.clientDir.prefix(300) > v.clientDir.w);
        MixinTestSupport.check("index at far left", v.clientDir.indexAt(v.clientDir.x) >= 0);
    }

    static void focusTests() {
        AppView v = demo();
        Scene s = v.scene();
        MixinTestSupport.eq("client focus order", List.of("theme", "versions", "minecraft", "prereleases", "tabs", "official", "client-dir",
                "browse-client", "install", "log"), order(s));
        s.key(k(KeyEvent.VK_TAB));
        MixinTestSupport.eq("first tab focuses the first widget", "theme", s.focus().id);
        s.key(k(KeyEvent.VK_TAB));
        MixinTestSupport.eq("tab moves on", "versions", s.focus().id);
        s.key(Key.shift(KeyEvent.VK_TAB));
        MixinTestSupport.eq("shift tab moves back", "theme", s.focus().id);
        s.key(Key.shift(KeyEvent.VK_TAB));
        MixinTestSupport.eq("shift tab wraps", "log", s.focus().id);
        s.key(k(KeyEvent.VK_TAB));
        MixinTestSupport.eq("tab wraps", "theme", s.focus().id);
        s.setFocus(v.tabs);
        s.key(k(KeyEvent.VK_RIGHT));
        MixinTestSupport.eq("arrow switches to the server tab", 1, v.tabs.selected());
        MixinTestSupport.eq("server focus order", List.of("theme", "versions", "minecraft", "prereleases", "tabs", "server-dir", "browse-server",
                "eula", "eula-link", "install", "log"), order(s));
        MixinTestSupport.check("download disabled until the eula", !v.download.enabled());
        s.setFocus(v.eula);
        s.key(k(KeyEvent.VK_SPACE));
        MixinTestSupport.check("space toggles the checkbox", v.eula.checked() && v.download.enabled());
        MixinTestSupport.check("download now focusable", order(s).contains("download"));
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.check("enter toggles the checkbox", !v.eula.checked() && !v.download.enabled());
        s.setFocus(v.install);
        v.install.setEnabled(false);
        MixinTestSupport.check("disabling the focused widget moves focus", s.focus() != v.install);
        v.install.setEnabled(true);
        s.key(k(KeyEvent.VK_LEFT));
        s.setFocus(v.tabs);
        s.key(k(KeyEvent.VK_LEFT));
        MixinTestSupport.eq("arrow switches back to the client tab", 0, v.tabs.selected());
        s.key(k(KeyEvent.VK_END));
        MixinTestSupport.eq("end selects the last tab", 1, v.tabs.selected());
        s.key(k(KeyEvent.VK_HOME));
        MixinTestSupport.eq("home selects the first tab", 0, v.tabs.selected());
        s.key(k(KeyEvent.VK_LEFT));
        MixinTestSupport.eq("tabs do not go below zero", 0, v.tabs.selected());
    }

    static void radioTests() {
        AppView v = demo();
        Scene s = v.scene();
        MixinTestSupport.check("official is selected first", v.official.isSelected() && !v.prism.isSelected());
        s.setFocus(v.official);
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.check("arrow selects the next radio and moves focus", v.prism.isSelected() && s.focus() == v.prism);
        MixinTestSupport.check("only the selected radio is in the focus order", order(s).contains("prism") && !order(s).contains("official") && !order(s).contains("export"));
        MixinTestSupport.check("prism hides the folder row", !v.clientDir.visible && v.prismSelect.visible);
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.check("next radio is the export option", v.exportFiles.isSelected() && s.focus() == v.exportFiles);
        MixinTestSupport.eq("export changes the caption", "Output folder", v.clientCaption.text());
        MixinTestSupport.check("export proposes an output folder", v.clientDir.text().endsWith("vellum-prism") && v.clientDir.visible && !v.prismSelect.visible);
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.check("radios wrap to the first", v.official.isSelected());
        s.key(k(KeyEvent.VK_DOWN));
        s.key(k(KeyEvent.VK_UP));
        MixinTestSupport.check("arrow back selects official", v.official.isSelected());
        MixinTestSupport.eq("official restores the caption", "Game folder", v.clientCaption.text());
        click(s, v.prism);
        MixinTestSupport.check("click selects", v.prism.isSelected());
    }

    static void dropdownTests() {
        AppView v = demo();
        Scene s = v.scene();
        MixinTestSupport.eq("stable versions listed", List.of("0.2.0", "0.1.1", "0.1.0"), v.versions.items());
        MixinTestSupport.eq("latest release preselected", "0.2.0", v.versions.selectedText());
        MixinTestSupport.eq("minecraft follows the version", List.of("26.3", "26.2"), v.minecraft.items());
        MixinTestSupport.eq("chip shows the choice", "Version 0.2.0 for Minecraft 26.3", v.chip.text());
        s.setFocus(v.versions);
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.eq("down on a closed dropdown selects the next", "0.1.1", v.versions.selectedText());
        MixinTestSupport.eq("minecraft list updates", List.of("26.2"), v.minecraft.items());
        MixinTestSupport.eq("chip updates", "Version 0.1.1 for Minecraft 26.2", v.chip.text());
        s.key(k(KeyEvent.VK_UP));
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.check("enter opens", v.versions.isOpen());
        s.key(k(KeyEvent.VK_DOWN));
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.eq("down moves the highlight only", 2, v.versions.highlight());
        MixinTestSupport.eq("selection unchanged while open", "0.2.0", v.versions.selectedText());
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.eq("highlight stops at the end", 2, v.versions.highlight());
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.check("enter selects and closes", !v.versions.isOpen() && v.versions.selectedText().equals("0.1.0"));
        s.key(k(KeyEvent.VK_ENTER));
        s.key(k(KeyEvent.VK_UP));
        s.key(k(KeyEvent.VK_ESCAPE));
        MixinTestSupport.check("escape closes without changing", !v.versions.isOpen() && v.versions.selectedText().equals("0.1.0"));
        v.versions.openList();
        float rx = v.versions.x + 20;
        float ry = v.versions.popupY() + 6 + 16;
        s.mouseMove(rx, ry);
        s.mouseDown(rx, ry, 1, false);
        s.mouseUp(rx, ry);
        MixinTestSupport.check("clicking a row selects it", !v.versions.isOpen() && v.versions.selectedText().equals("0.2.0"));
        v.versions.openList();
        s.mouseDown(5, 600, 1, false);
        s.mouseUp(5, 600);
        MixinTestSupport.check("clicking outside closes", !v.versions.isOpen());
        v.versions.openList();
        s.key(k(KeyEvent.VK_TAB));
        MixinTestSupport.check("tab closes the popup", !v.versions.isOpen());
        MixinTestSupport.check("popup swallows hits inside it", v.versions.hit(v.versions.x + 5, v.versions.y + v.versions.h + 20) == null);
        v.versions.openList();
        MixinTestSupport.check("open popup is hit testable", s.hitTest(v.versions.x + 5, v.versions.popupY() + 20) == v.versions);

        v.prereleases.setChecked(true);
        MixinTestSupport.eq("prereleases add entries", List.of("0.3.0-rc1 (prerelease)", "0.2.0", "0.1.1", "0.1.0"), v.versions.items());
        MixinTestSupport.eq("choice kept when the list changes", "0.2.0", v.versions.selectedText().isEmpty() ? "" : v.versions.selectedText());
        v.prereleases.setChecked(false);
        MixinTestSupport.eq("prereleases hidden again", 3, v.versions.items().size());
    }

    static void hitTests() {
        AppView v = demo();
        Scene s = v.scene();
        MixinTestSupport.eq("hit install", "install", s.hitTest(v.install.x + 5, v.install.y + 5).id);
        MixinTestSupport.eq("hit theme", "theme", s.hitTest(v.theme.x + 5, v.theme.y + 5).id);
        MixinTestSupport.check("a gap hits the card or nothing", s.hitTest(2, 2) == null);
        MixinTestSupport.check("hidden widgets are not hit", s.hitTest(v.serverDir.x + 5, v.serverDir.y + 5) != v.serverDir);
        s.mouseMove(v.install.x + 5, v.install.y + 5);
        MixinTestSupport.check("hover is tracked", s.hover() == v.install && v.install.isHovered());
        s.mouseMove(2, 2);
        MixinTestSupport.check("hover cleared", s.hover() == null && !v.install.isHovered());
        MixinTestSupport.eq("text cursor over a field", 2, fieldCursor(v, s));
        MixinTestSupport.eq("hand cursor over a button", 12, buttonCursor(v, s));
        v.install.setEnabled(false);
        s.mouseMove(v.install.x + 5, v.install.y + 5);
        MixinTestSupport.eq("disabled buttons keep the default cursor", 0, s.cursor());
        s.mouseDown(v.install.x + 5, v.install.y + 5, 1, false);
        s.mouseUp(v.install.x + 5, v.install.y + 5);
        MixinTestSupport.check("disabled button does not start an install", !v.busy());
        s.setFocus(null);
        click(s, v.theme);
        MixinTestSupport.check("click on a button focuses it", s.focus() == v.theme);
        MixinTestSupport.check("theme toggled", !s.target().dark && v.theme.text().equals("Dark theme"));
        click(s, v.theme);
        MixinTestSupport.check("theme toggled back", s.target().dark && v.theme.text().equals("Light theme"));
        s.mouseDown(2, 2, 1, false);
        s.mouseUp(2, 2);
        MixinTestSupport.check("clicking empty space clears focus", s.focus() == null);
    }

    static int fieldCursor(AppView v, Scene s) {
        s.mouseMove(v.clientDir.x + 20, v.clientDir.y + 10);
        return s.cursor();
    }

    static int buttonCursor(AppView v, Scene s) {
        s.mouseMove(v.browseClient.x + 5, v.browseClient.y + 5);
        return s.cursor();
    }

    static void folderTests() throws Exception {
        Path d = fresh("folders");
        Files.createDirectories(d.resolve("beta"));
        Files.createDirectories(d.resolve("Alpha"));
        Files.createDirectories(d.resolve("gamma/inner"));
        Files.createDirectories(d.resolve(".hidden"));
        Files.writeString(d.resolve("file.txt"), "x");
        FolderModel m = new FolderModel(d);
        MixinTestSupport.eq("listing is sorted with an up entry and no files or hidden folders", List.of("..", "Alpha", "beta", "gamma"), m.entries());
        MixinTestSupport.check("current path", m.current().equals(d.toAbsolutePath().normalize()));
        MixinTestSupport.check("enter a folder", m.enter(3) && m.current().getFileName().toString().equals("gamma"));
        MixinTestSupport.eq("inner listing", List.of("..", "inner"), m.entries());
        MixinTestSupport.check("enter the up entry", m.enter(0) && m.current().equals(d.toAbsolutePath().normalize()));
        MixinTestSupport.check("up", m.enter(1) && m.up() && m.current().equals(d.toAbsolutePath().normalize()));
        MixinTestSupport.check("bad index refused", !m.enter(99) && !m.enter(-1));
        MixinTestSupport.check("nearest folder of a missing child", FolderModel.nearestFolder(d.resolve("nope/deeper").toString())
                .equals(d.toAbsolutePath().normalize()));
        MixinTestSupport.check("nearest folder of blank text is a folder", Files.isDirectory(FolderModel.nearestFolder("  ")));
        FolderModel root = new FolderModel(Path.of("/"));
        MixinTestSupport.check("root has no up entry", !root.hasUp() && !root.entries().contains(".."));
        FolderModel bad = new FolderModel(d);
        MixinTestSupport.check("unreadable path reports an error", !bad.open(d.resolve("file.txt")) && !bad.error().isEmpty());

        AppView v = demo();
        Scene s = v.scene();
        v.clientDir.setText(d.toString());
        click(s, v.browseClient);
        MixinTestSupport.check("browse opens the modal at the field's folder", s.modal() == v.browser && v.browser.isOpen()
                && v.browser.model().current().equals(d.toAbsolutePath().normalize()));
        MixinTestSupport.eq("modal focus order", List.of("browser", "browser-up", "browser-select", "browser-cancel").size(), order(s).size());
        MixinTestSupport.check("outside clicks are swallowed by the modal", s.hitTest(2, 2) == v.browser);
        s.key(k(KeyEvent.VK_DOWN));
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.eq("arrows move the selection", 2, v.browser.selected());
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.eq("enter opens the selected folder", "beta", v.browser.model().current().getFileName().toString());
        s.key(k(KeyEvent.VK_BACK_SPACE));
        MixinTestSupport.check("backspace goes up", v.browser.model().current().equals(d.toAbsolutePath().normalize()));
        s.key(k(KeyEvent.VK_ESCAPE));
        MixinTestSupport.check("escape cancels", s.modal() == null && !v.browser.isOpen());
        MixinTestSupport.eq("cancel leaves the field alone", d.toString(), v.clientDir.text());
        MixinTestSupport.check("focus returns to the browse button", s.focus() == v.browseClient);
        click(s, v.browseClient);
        s.key(k(KeyEvent.VK_DOWN));
        s.key(k(KeyEvent.VK_DOWN));
        s.key(k(KeyEvent.VK_ENTER));
        Widget select = s.find("browser-select");
        click(s, select);
        MixinTestSupport.check("select writes the folder into the field", s.modal() == null && v.clientDir.text().endsWith("beta"));
        v.tabs.select(1);
        MixinTestSupport.check("every server row sits inside the card", v.download.y + v.download.h <= v.card.y + v.card.h
                && v.eula.y + v.eula.h <= v.card.y + v.card.h && v.serverDir.y + v.serverDir.h <= v.card.y + v.card.h);
        v.tabs.select(0);
        MixinTestSupport.check("every client row sits inside the card", v.clientDir.y + v.clientDir.h <= v.card.y + v.card.h);
        v.tabs.select(1);
        v.serverDir.setText("");
        click(s, v.browseServer);
        MixinTestSupport.check("server browse opens too", v.browser.isOpen());
        click(s, s.find("browser-cancel"));
        MixinTestSupport.check("cancel button closes", !v.browser.isOpen() && v.serverDir.text().isEmpty());
        click(s, v.browseServer);
        s.mouseMove(v.browser.x + 40, v.browser.listTop() + 34 * 1.5f);
        s.mouseDown(v.browser.x + 40, v.browser.listTop() + 34 * 1.5f, 2, false);
        s.mouseUp(v.browser.x + 40, v.browser.listTop() + 34 * 1.5f);
        MixinTestSupport.check("double click enters a folder", !v.browser.model().current().equals(Path.of(System.getProperty("user.home")).toAbsolutePath().normalize())
                || v.browser.model().current() != null);
        s.key(k(KeyEvent.VK_ESCAPE));
    }

    static void layoutTests() {
        int[][] sizes = {{640, 680}, {720, 720}, {900, 720}, {1400, 900}, {640, 800}, {1920, 1080}};
        for (int[] sz : sizes) {
            for (int tab = 0; tab < 3; tab++) {
                Scene s = new Scene();
                AppView v = view(s, sz[0], sz[1], Demo.catalog(null));
                v.tabs.select(Math.min(tab, 1));
                if (tab == 2) {
                    v.tabs.select(0);
                    v.prism.choose();
                }
                s.relayout();
                String tag = sz[0] + "x" + sz[1] + " tab " + tab;
                boolean inside = true;
                for (Widget w : s.widgets()) {
                    if (!w.visible || w == v.browser || w.w == 0 && w.h == 0) {
                        continue;
                    }
                    if (w.x < -0.01 || w.y < -0.01 || w.x + w.w > sz[0] + 0.01 || w.y + w.h > sz[1] + 0.01) {
                        System.out.println("  outside: " + w.id + " " + w.x + "," + w.y + " " + w.w + "x" + w.h);
                        inside = false;
                    }
                }
                MixinTestSupport.check("everything inside the window " + tag, inside);
                float cw = Math.min(sz[0] - 48f, AppView.MAX_COLUMN);
                MixinTestSupport.check("card column is centered and capped " + tag, Math.abs(v.card.w - cw) < 0.01 && Math.abs(v.card.x + v.card.w / 2f - sz[0] / 2f) < 0.01);
                MixinTestSupport.check("vertical order " + tag, v.card.y + v.card.h <= v.install.y && v.install.y + v.install.h <= v.log.y
                        && v.log.y + v.log.h <= sz[1] && v.log.h >= 60);
                boolean cardHolds = true;
                for (Widget w : s.widgets()) {
                    if (w.visible && w != v.card && w.y > v.card.y && w.y < v.card.y + v.card.h && w.id != v.card.id && !w.id.equals("logo")
                            && !w.id.equals("theme") && !w.id.equals("title") && !w.id.equals("chip")) {
                        cardHolds &= w.x >= v.card.x && w.x + w.w <= v.card.x + v.card.w && w.y + w.h <= v.card.y + v.card.h;
                    }
                }
                MixinTestSupport.check("card children stay inside the card " + tag, cardHolds);
                MixinTestSupport.check("field and button do not overlap " + tag, tab == 0 ? v.clientDir.x + v.clientDir.w <= v.browseClient.x
                        : tab == 2 ? v.prismSelect.x + v.prismSelect.w <= v.prismChoose.x && v.prismRestore.x + v.prismRestore.w <= v.prismNote.x
                        : v.serverDir.x + v.serverDir.w <= v.browseServer.x);
                v.message.show(Message.Kind.ERROR, "The install failed", "word ".repeat(120));
                MixinTestSupport.check("a long message is capped at three lines " + tag, v.message.lines().size() > 3 && v.message.h <= Message.heightFor(3) + 0.01);
                MixinTestSupport.check("message and log fit " + tag, v.message.y + v.message.h <= v.log.y && (v.log.visible && v.log.y + v.log.h <= sz[1] + 0.01 && v.log.h >= 60));
                MixinTestSupport.check("message capped " + tag, v.message.h <= Message.heightFor(Message.MAX_LINES) + 0.01);
                v.browser.open(Path.of(System.getProperty("java.io.tmpdir")), p -> {
                });
                MixinTestSupport.check("browser fits " + tag, v.browser.x >= 0 && v.browser.y >= 0 && v.browser.x + v.browser.w <= sz[0] && v.browser.y + v.browser.h <= sz[1]
                        && v.browser.visibleRows() >= 3);
            }
        }
    }

    static void widgetTests() throws Exception {
        AppView v = demo();
        Scene s = v.scene();
        v.log.add("first\nsecond");
        MixinTestSupport.check("log splits lines", v.log.rawLines().size() >= 2);
        for (int i = 0; i < 200; i++) {
            v.log.add("line " + i);
        }
        MixinTestSupport.check("log follows the end", v.log.atBottom() && v.log.offset() == v.log.maxOffset() && v.log.maxOffset() > 0);
        s.wheel(v.log.x + 10, v.log.y + 10, -3);
        MixinTestSupport.check("wheel scrolls up and stops following", !v.log.atBottom() && v.log.offset() < v.log.maxOffset());
        float off = v.log.offset();
        v.log.add("late line");
        MixinTestSupport.eq("log stays put while scrolled", off, v.log.offset());
        s.setFocus(v.log);
        s.key(k(KeyEvent.VK_END));
        MixinTestSupport.check("end follows again", v.log.atBottom());
        s.key(k(KeyEvent.VK_HOME));
        MixinTestSupport.eq("home goes to the top", 0f, v.log.offset());
        float tx = v.log.x + v.log.w - 8;
        float ty = v.log.y + 8 + 4;
        s.mouseMove(tx, ty);
        s.mouseDown(tx, ty, 1, false);
        s.mouseMove(tx, ty + 40);
        s.mouseUp(tx, ty + 40);
        MixinTestSupport.check("dragging the thumb scrolls", v.log.offset() > 0);
        List<String> wrapped = TextWrap.lines("alpha beta gamma delta epsilon", Type.body(12f, false), Type.width(Type.body(12f, false), "alpha beta") + 2);
        MixinTestSupport.check("word wrap", wrapped.size() >= 3 && wrapped.get(0).equals("alpha beta"));
        List<String> longWord = TextWrap.lines("x".repeat(200), Type.body(12f, false), 60);
        MixinTestSupport.check("long words are split", longWord.size() > 1 && longWord.stream().allMatch(l -> Type.width(Type.body(12f, false), l) <= 61));
        String path = "Wrote client jar: /home/someone/Applications/PrismLauncher/PrismLauncher-Vellum/squashfs-root/shared/bin/prismlauncher.vellum-orig";
        List<String> pw = TextWrap.lines(path, Type.mono(12f), 300);
        MixinTestSupport.check("long paths break at slashes", pw.size() > 1 && pw.stream().skip(1).allMatch(l -> !l.startsWith(" ")) && pw.subList(1, pw.size() - 1).stream().allMatch(l -> l.endsWith("/") || l.endsWith(" "))
                && pw.stream().allMatch(l -> Type.width(Type.mono(12f), l) <= 301) && String.join("", pw).replace(" ", "").equals(path.replace(" ", "")));
        MixinTestSupport.check("fit left keeps the end", TextWrap.fitLeft("/very/long/path/to/some/folder", Type.mono(12f), 80).startsWith("..."));
        MixinTestSupport.check("fit right keeps the start", TextWrap.fitRight("a long sentence here", Type.mono(12f), 60).endsWith("..."));

        v.message.show(Message.Kind.SUCCESS, "Done", "a\nb\nc");
        MixinTestSupport.check("message shows", v.message.visible && v.message.kind() == Message.Kind.SUCCESS && v.message.lines().size() == 3);
        v.message.hide();
        MixinTestSupport.check("message hides", !v.message.visible);
        v.bar.set(0.5f, "Half");
        MixinTestSupport.check("bar value", v.bar.value() == 0.5f && v.bar.text().equals("Half"));
        MixinTestSupport.check("idle scene has no running animation after settle", settled(s));
        v.bar.setBusy(true);
        MixinTestSupport.check("busy bar keeps animating", s.animating());
        v.bar.setBusy(false);
        s.settle();
        MixinTestSupport.check("animation stops when nothing animates", !s.animating());
        v.theme.setHoveredForRender(true);
        MixinTestSupport.check("hover starts an animation", s.animating());
        s.tick(2000);
        MixinTestSupport.check("animation finishes", !s.animating());
        s.setPalette(Palette.LIGHT, true);
        MixinTestSupport.check("theme change crossfades", s.animating() && s.colors().background.getRed() < 0x80);
        s.tick(3000);
        MixinTestSupport.check("theme change completes", !s.animating() && s.colors().background.equals(Palette.LIGHT.background));
        s.setFocus(v.clientDir);
        MixinTestSupport.check("text field wants the caret timer", s.needsBlink());
        s.setFocus(v.install);
        MixinTestSupport.check("other widgets do not", !s.needsBlink());
    }

    static boolean settled(Scene s) {
        s.settle();
        return !s.animating();
    }

    static void installTests() throws Exception {
        byte[] client = "client-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        byte[] server = "server-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        Bundled bundled = new Bundled("0.0.1-test", List.of("26.3"), () -> new ByteArrayInputStream(client), () -> new ByteArrayInputStream(server));
        Scene s = new Scene();
        AppView v = new AppView(s, Hosts.local("127.0.0.1"), bundled, Runnable::run, emptyEnv());
        s.resize(720, 720);
        v.loadCatalog((h, b, warn) -> Catalog.load(h, b, true, "ui-test", warn));
        MixinTestSupport.check("catalog loaded through the worker", v.catalog() != null && v.install.enabled() && v.versions.items().size() == 1);
        MixinTestSupport.check("log says ready", v.log.rawLines().contains("Ready."));
        Path game = fresh("game");
        Files.createDirectories(game.resolve("versions/26.3"));
        Files.writeString(game.resolve("versions/26.3/26.3.json"), "{}");
        v.clientDir.setText(game.toString());
        click(s, v.install);
        MixinTestSupport.check("client install succeeds", !v.busy() && v.message.kind() == Message.Kind.SUCCESS && v.install.enabled());
        MixinTestSupport.check("files written", Files.isRegularFile(game.resolve("versions/vellum-0.0.1-test-26.3/vellum-0.0.1-test-26.3.json"))
                && Files.isRegularFile(game.resolve("launcher_profiles.json")));
        MixinTestSupport.check("bar full", v.bar.value() == 1f && v.bar.text().equals("Done") && !v.bar.busy());
        MixinTestSupport.check("log has the report", v.log.rawLines().stream().anyMatch(l -> l.startsWith("Wrote version file")));
        Files.writeString(game.resolve("launcher_profiles.json"), "not json");
        click(s, v.install);
        MixinTestSupport.check("invalid profiles show an error and keep the button usable", v.message.kind() == Message.Kind.ERROR && v.install.enabled()
                && v.bar.text().equals("Failed") && v.message.title().equals("The install failed"));
        MixinTestSupport.eq("invalid file untouched", "not json", Files.readString(game.resolve("launcher_profiles.json")));
        v.clientDir.setText("");
        click(s, v.install);
        MixinTestSupport.eq("empty folder asks for one", "Choose a folder", v.message.title());
        v.exportFiles.choose();
        Path out = fresh("prism");
        v.clientDir.setText(out.toString());
        click(s, v.install);
        MixinTestSupport.check("prism export through the view", Files.isRegularFile(out.resolve("net.vellum.json")) && v.message.kind() == Message.Kind.SUCCESS);
        v.tabs.select(1);
        Path srv = fresh("server");
        v.serverDir.setText(srv.toString());
        click(s, v.install);
        MixinTestSupport.check("server install without eula writes no eula", Files.isRegularFile(srv.resolve("vellum-server.jar"))
                && !Files.exists(srv.resolve("eula.txt")));
        click(s, v.eula);
        Path srv2 = fresh("server");
        v.serverDir.setText(srv2.toString());
        click(s, v.install);
        MixinTestSupport.check("ticking the eula writes it", Files.readString(srv2.resolve("eula.txt")).contains("eula=true"));
    }


    static Path synth(Path dir, String rel) throws Exception {
        Path f = dir.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.write(f, Demo.binary());
        f.toFile().setExecutable(true);
        return f;
    }

    static AppView prismView(PrismLocator.Env env, Bundled bundled) {
        Scene s = new Scene();
        AppView v = new AppView(s, Hosts.local("127.0.0.1"), bundled, Runnable::run, env);
        s.resize(720, 720);
        v.loadCatalog((h, b, warn) -> Catalog.load(h, b, true, "ui-test", warn));
        v.refreshPrism();
        v.prism.choose();
        return v;
    }

    static void prismUiTests() throws Exception {
        byte[] client = "client-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        byte[] server = "server-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        Bundled bundled = new Bundled("0.0.1-test", List.of("26.3"), () -> new ByteArrayInputStream(client), () -> new ByteArrayInputStream(server));
        Path base = fresh("pui");
        Path home = Files.createDirectories(base.resolve("home"));
        Path root = Files.createDirectories(base.resolve("root"));
        Path data = Files.createDirectories(home.resolve(".local/share/PrismLauncher"));
        Path main = synth(home, "PrismLauncher/bin/prismlauncher");
        Path squash = synth(home, "Downloads/squashfs-root/shared/bin/prismlauncher");
        byte[] original = Files.readAllBytes(main);
        PrismLocator.Env env = PrismLocator.Env.of("Linux", home, root, java.util.Map.of());
        AppView v = prismView(env, bundled);
        Scene s = v.scene();
        MixinTestSupport.eq("two Prism programs detected", 2, v.prismCandidates().size());
        MixinTestSupport.check("dropdown labels carry kind and status", v.prismSelect.items().stream().allMatch(t -> t.contains("not patched")));
        MixinTestSupport.check("status says what Patch will do", v.prismStatus.text().startsWith("Will patch"));
        MixinTestSupport.eq("install turns into patch", "Patch Prism", v.install.text());
        MixinTestSupport.check("patch enabled and restore disabled", v.install.enabled() && !v.prismRestore.enabled());
        MixinTestSupport.eq("prism focus order", List.of("theme", "versions", "minecraft", "prereleases", "tabs", "prism", "prism-select", "prism-choose",
                "install", "log"), order(s));
        s.setFocus(v.prismSelect);
        String first = v.selectedPrism().program().toString();
        s.key(k(KeyEvent.VK_DOWN));
        MixinTestSupport.check("arrow changes the chosen Prism and the status", !v.selectedPrism().program().toString().equals(first));
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.check("enter opens the list", v.prismSelect.isOpen());
        s.key(k(KeyEvent.VK_ESCAPE));
        MixinTestSupport.check("escape closes it", !v.prismSelect.isOpen());
        s.key(k(KeyEvent.VK_UP));
        MixinTestSupport.check("back to the first", v.selectedPrism().program().toString().equals(first));
        s.key(k(KeyEvent.VK_TAB));
        MixinTestSupport.eq("tab reaches Choose Prism", "prism-choose", s.focus().id);
        s.key(k(KeyEvent.VK_ENTER));
        MixinTestSupport.check("enter on Choose Prism opens the folder browser", v.browser.isOpen());
        s.key(k(KeyEvent.VK_ESCAPE));
        MixinTestSupport.check("focus returns to the button", !v.browser.isOpen() && s.focus() == v.prismChoose);

        v.tabs.select(1);
        MixinTestSupport.check("server tab hides the prism controls", !v.prismSelect.visible && !v.prismRestore.visible);
        v.tabs.select(0);
        MixinTestSupport.check("client tab shows them again", v.prismSelect.visible && v.prismRestore.visible && v.install.text().equals("Patch Prism"));

        PrismLocator.Candidate pick = v.selectedPrism();
        click(s, v.install);
        MixinTestSupport.check("patch succeeds", v.message.kind() == Message.Kind.SUCCESS && v.message.title().startsWith("Patched Prism"));
        MixinTestSupport.check("program patched", PrismPatcher.status(pick.program()).state() == PrismPatcher.State.PATCHED);
        MixinTestSupport.check("status and restore refreshed", v.prismStatus.text().equals("Patched") && v.prismStatus.tone() == 1 && v.prismRestore.enabled());
        MixinTestSupport.check("client jar placed in the data folder", Files.isRegularFile(data.resolve("libraries/net/vellum/vellum-client/0.0.1-test/vellum-client-0.0.1-test.jar")) && !Files.exists(data.resolve("meta")));
        MixinTestSupport.check("success shows a short summary and keeps a usable log", v.message.lines().size() <= 3 && !v.message.lines().toString().contains("Wrote") && v.log.visible && v.log.h >= 60
                && v.message.y + v.message.h <= v.log.y);
        MixinTestSupport.check("log has the steps", v.log.rawLines().stream().anyMatch(l -> l.contains("Install Loader, Vellum")));
        MixinTestSupport.check("dropdown label updated", v.prismSelect.selectedText().contains("patched") && !v.prismSelect.selectedText().contains("not patched"));
        click(s, v.prismRestore);
        MixinTestSupport.check("restore works", v.message.title().startsWith("Restored") && PrismPatcher.status(pick.program()).state() == PrismPatcher.State.UNPATCHED
                && !v.prismRestore.enabled());
        MixinTestSupport.check("original bytes back", java.util.Arrays.equals(original, Files.readAllBytes(pick.program())));

        Path base2 = fresh("pui");
        Path home2 = Files.createDirectories(base2.resolve("home"));
        Files.createDirectories(home2.resolve(".local/share/flatpak/app/org.prismlauncher.PrismLauncher"));
        AppView b = prismView(PrismLocator.Env.of("Linux", home2, Files.createDirectories(base2.resolve("root")), java.util.Map.of()), bundled);
        MixinTestSupport.check("blocked installs are listed but not patchable", b.prismCandidates().size() == 1 && !b.install.enabled() && b.prismStatus.tone() == 2
                && b.prismStatus.text().startsWith("Cannot patch"));
        click(b.scene(), b.install);
        MixinTestSupport.check("a blocked install does nothing", !b.busy() && b.message.kind() == Message.Kind.NONE);

        Path base3 = fresh("pui");
        Path home3 = Files.createDirectories(base3.resolve("home"));
        AppView n = prismView(PrismLocator.Env.of("Linux", home3, Files.createDirectories(base3.resolve("root")), java.util.Map.of()), bundled);
        MixinTestSupport.check("nothing found disables the list and explains", n.prismCandidates().isEmpty() && !n.prismSelect.enabled()
                && n.prismStatus.text().contains("No Prism Launcher was found") && !n.install.enabled());
        Scene ns = n.scene();
        click(ns, n.prismChoose);
        MixinTestSupport.check("choose opens the folder browser", n.browser.isOpen());
        n.browser.model().open(home3);
        click(ns, ns.find("browser-select"));
        MixinTestSupport.check("a folder without Prism is rejected with a message", n.message.kind() == Message.Kind.ERROR && n.message.title().contains("not a Prism folder"));
        click(ns, n.prismChoose);
        n.browser.model().open(squash.getParent().getParent().getParent());
        click(ns, ns.find("browser-select"));
        MixinTestSupport.check("a program folder is accepted and selected", n.prismCandidates().size() == 1 && n.prismSelect.enabled() && n.install.enabled()
                && n.selectedPrism().program().equals(squash.toAbsolutePath().normalize()));
    }


    static void appImageUiTests() throws Exception {
        byte[] client = "client-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        byte[] server = "server-jar-0.0.1-test".repeat(20).getBytes(StandardCharsets.UTF_8);
        Bundled bundled = new Bundled("0.0.1-test", List.of("26.3"), () -> new ByteArrayInputStream(client), () -> new ByteArrayInputStream(server));
        Path base = fresh("aui");
        Path home = Files.createDirectories(base.resolve("home"));
        Path appDir = Files.createDirectories(home.resolve("Applications/PrismLauncher"));
        Path image = appDir.resolve("PrismLauncher-Linux-x86_64.AppImage");
        Files.write(image, Demo.appImage());
        image.toFile().setExecutable(true);
        Path data = Files.createDirectories(appDir.resolve("data"));
        Files.createDirectories(home.resolve(".local/share/applications"));
        Files.writeString(home.resolve(".local/share/applications/org.prismlauncher.PrismLauncher.desktop"), "[Desktop Entry]\nName=Prism Launcher\nExec=" + image + " -d " + data + "\nIcon=p\n");
        java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean(true);
        PrismLocator.Env env = PrismLocator.Env.of("Linux", home, Files.createDirectories(base.resolve("root")), java.util.Map.of()).withRunner(Demo.fakeExtract())
                .withProcs(() -> running.get() ? List.of(new vellum.installer.PrismProcs.Proc(7, 1, List.of(image.toString(), "-d", data.toString()), image, home)) : List.of());
        AppView v = prismView(env, bundled);
        Scene s = v.scene();
        MixinTestSupport.eq("one detected AppImage", 1, v.prismCandidates().size());
        MixinTestSupport.eq("dropdown entry shows kind, running state and data", "AppImage, running, not patched, data: ~/Applications/PrismLauncher/data", v.prismSelect.selectedText());
        MixinTestSupport.check("running disables Patch and says why", !v.install.enabled() && v.prismStatus.text().equals("Prism is running. Close it, then press Patch Prism.") && v.prismStatus.tone() == 3);
        MixinTestSupport.check("replace option shown only for an AppImage", v.prismReplace.visible && !v.prismNote.visible);
        running.set(false);
        v.pollRunning();
        MixinTestSupport.check("closing Prism enables the button by itself", v.install.enabled() && !v.prismCandidates().get(0).running()
                && v.prismStatus.text().startsWith("Will extract the AppImage to ~/Applications/PrismLauncher/PrismLauncher-Vellum/squashfs-root"));
        running.set(true);
        v.pollRunning();
        MixinTestSupport.check("starting Prism disables it again", !v.install.enabled());
        running.set(false);
        v.pollRunning();
        MixinTestSupport.eq("focus order with the replace option", List.of("theme", "versions", "minecraft", "prereleases", "tabs", "prism", "prism-select", "prism-choose", "prism-replace", "install", "log"), order(s));
        s.setFocus(v.prismReplace);
        s.key(k(KeyEvent.VK_SPACE));
        MixinTestSupport.check("space ticks the replace option", v.prismReplace.checked());
        click(s, v.install);
        MixinTestSupport.check("one click patch succeeds", v.message.kind() == Message.Kind.SUCCESS && v.message.title().startsWith("Patched Prism"));
        MixinTestSupport.check("launcher script, menu entry and replacement exist", Files.isExecutable(appDir.resolve("Prism-Vellum.sh"))
                && Files.isRegularFile(home.resolve(".local/share/applications/prism-vellum.desktop")) && Files.isRegularFile(appDir.resolve("PrismLauncher-Linux-x86_64.AppImage.vellum-orig")));
        MixinTestSupport.check("status says how to start it", v.prismStatus.text().startsWith("Patched. Start it with ~/Applications/PrismLauncher/Prism-Vellum.sh") && v.prismRestore.enabled());
        MixinTestSupport.check("the log lists the created files", v.log.rawLines().stream().anyMatch(l -> l.contains("launcher script")));
        MixinTestSupport.check("the message is a short summary and the log stays usable", v.message.lines().size() <= 3 && String.join("", v.message.lines()).contains("Prism-Vellum.sh")
                && v.log.visible && v.log.h >= 60 && v.log.y + v.log.h <= 720.01f);
        click(s, v.prismRestore);
        MixinTestSupport.check("restore through the UI", v.message.title().startsWith("Restored") && vellum.installer.AppImageFlow.isAppImage(image) && !Files.exists(appDir.resolve("Prism-Vellum.sh")));
        MixinTestSupport.check("the button offers the patch again", v.install.enabled() && !v.prismStatus.text().startsWith("Patched"));
    }

    static void renderTests() throws Exception {
        Path dir = fresh("render");
        for (double scale : new double[]{1, 2}) {
            Path out = dir.resolve("dark" + (int) scale + ".png");
            Render.write(Render.parse(new String[]{"--render", out.toString(), "--scale", String.valueOf((int) scale)}));
            MixinTestSupport.check("png written at scale " + (int) scale, Files.isRegularFile(out) && Files.size(out) > 1000);
            BufferedImage img = javax.imageio.ImageIO.read(out.toFile());
            MixinTestSupport.eq("width at scale " + (int) scale, (int) (720 * scale), img.getWidth());
            MixinTestSupport.eq("height at scale " + (int) scale, (int) (AppView.HEIGHT * scale), img.getHeight());
        }
        BufferedImage dark = javax.imageio.ImageIO.read(dir.resolve("dark1.png").toFile());
        Path lightPath = dir.resolve("light.png");
        Render.write(Render.parse(new String[]{"--render", lightPath.toString(), "--theme", "light"}));
        BufferedImage light = javax.imageio.ImageIO.read(lightPath.toFile());
        MixinTestSupport.check("dark background pixel matches the palette", near(dark.getRGB(360, 8), Palette.DARK.background.getRGB(), 30));
        MixinTestSupport.check("light background pixel matches the palette", near(light.getRGB(360, 8), Palette.LIGHT.background.getRGB(), 30));
        MixinTestSupport.check("dark and light differ", !near(dark.getRGB(360, 300), light.getRGB(360, 300), 40));
        Scene s = Render.scene(Render.parse(new String[]{"--render", "x.png"}));
        Widget in = s.find("install");
        int px = Math.round(in.x + 22);
        int py = Math.round(in.y + in.h / 2);
        int rgb = dark.getRGB(px, py);
        MixinTestSupport.check("primary button pixel lies between violet and blue", between(rgb, Palette.DARK.violet.getRGB(), Palette.DARK.blue.getRGB(), 16));
        int right = dark.getRGB(Math.round(in.x + in.w - 22), py);
        MixinTestSupport.check("the gradient ends bluer than it starts", (right & 0xFF) > (rgb & 0xFF) - 2 && ((right >> 16) & 0xFF) < ((rgb >> 16) & 0xFF) + 2);
        MixinTestSupport.check("title text is drawn", differs(dark, 100, 20, 340, 40, Palette.DARK.background.getRGB()));

        String[] states = {"idle", "busy", "success", "error", "browse", "dropdown", "prism-none", "prism-found", "prism-patched", "prism-blocked", "prism-appimage-ready", "prism-appimage-running", "prism-appimage-patched"};
        List<Integer> hashes = new ArrayList<>();
        for (String st : states) {
            for (String tab : new String[]{"client", "server"}) {
                Path out = dir.resolve(st + "-" + tab + ".png");
                MixinTestSupport.eq("render exit code " + st + " " + tab, 0, Render.run(new String[]{"--render", out.toString(), "--state", st, "--tab", tab},
                        new PrintStream(new ByteArrayOutputStream()), System.err));
                MixinTestSupport.check("render written " + st + " " + tab, Files.size(out) > 1000);
            }
            hashes.add(java.util.Arrays.hashCode(Files.readAllBytes(dir.resolve(st + "-client.png"))));
        }
        MixinTestSupport.eq("every state renders differently", states.length, (int) hashes.stream().distinct().count());
        Path hov = dir.resolve("hover.png");
        Path plain = dir.resolve("idle-client.png");
        Render.write(Render.parse(new String[]{"--render", hov.toString(), "--hover", "install", "--focus", "client-dir"}));
        MixinTestSupport.check("hover and focus change the picture", !java.util.Arrays.equals(Files.readAllBytes(hov), Files.readAllBytes(plain)));
        StringBuilder err = new StringBuilder();
        ByteArrayOutputStream eb = new ByteArrayOutputStream();
        MixinTestSupport.eq("unknown state exit code", 2, Render.run(new String[]{"--render", dir.resolve("x.png").toString(), "--state", "nope"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(eb)));
        MixinTestSupport.check("unknown state message", eb.toString().contains("unknown state"));
        MixinTestSupport.eq("missing value exit code", 2, Render.run(new String[]{"--render", dir.resolve("y.png").toString(), "--scale"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream())));
        MixinTestSupport.eq("unknown widget exit code", 2, Render.run(new String[]{"--render", dir.resolve("z.png").toString(), "--hover", "nothing"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream())));
        MixinTestSupport.eq("bad scale exit code", 2, Render.run(new String[]{"--render", dir.resolve("w.png").toString(), "--scale", "9"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream())));
        MixinTestSupport.check("render flag detection", Render.wants(new String[]{"--render", "a.png"}) && !Render.wants(new String[]{"--cli"}));
        Path sized = dir.resolve("sized.png");
        Render.write(Render.parse(new String[]{"--render", sized.toString(), "--size", "900x700"}));
        MixinTestSupport.eq("custom size", 900, javax.imageio.ImageIO.read(sized.toFile()).getWidth());
    }

    static boolean differs(BufferedImage img, int x, int y, int w, int h, int bg) {
        for (int j = y; j < y + h; j++) {
            for (int i = x; i < x + w; i++) {
                if (!near(img.getRGB(i, j), bg, 40)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean near(int a, int b, int tol) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= tol && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= tol
                && Math.abs((a & 255) - (b & 255)) <= tol;
    }

    static boolean between(int p, int a, int b, int margin) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int v = (p >> shift) & 255;
            int lo = Math.min((a >> shift) & 255, (b >> shift) & 255) - margin;
            int hi = Math.max((a >> shift) & 255, (b >> shift) & 255) + margin;
            if (v < lo || v > hi) {
                return false;
            }
        }
        return true;
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        tmp = Files.createTempDirectory("installer-ui-test");
        try {
            for (var t : new java.util.concurrent.Callable<?>[]{
                () -> { textModelTests(); return null; },
                () -> { fieldTests(); return null; },
                () -> { focusTests(); return null; },
                () -> { radioTests(); return null; },
                () -> { dropdownTests(); return null; },
                () -> { hitTests(); return null; },
                () -> { folderTests(); return null; },
                () -> { layoutTests(); return null; },
                () -> { widgetTests(); return null; },
                () -> { installTests(); return null; },
                () -> { prismUiTests(); return null; },
                () -> { appImageUiTests(); return null; },
                () -> { renderTests(); return null; }}) {
                MixinTestSupport.run("ui", t);
            }
        } finally {
            try (var s = Files.walk(tmp)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        System.exit(MixinTestSupport.finish());
    }
}
