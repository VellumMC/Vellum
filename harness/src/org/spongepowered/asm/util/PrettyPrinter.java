package org.spongepowered.asm.util;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.logging.Level;
import org.spongepowered.asm.service.MixinService;

public class PrettyPrinter {
    public interface IPrettyPrintable {
        void print(PrettyPrinter printer);
    }

    private interface ILine {
        String render(int width);
    }

    private record Text(String text, boolean centred) implements ILine {
        @Override
        public String render(int width) {
            if (!centred || text.length() >= width) {
                return text;
            }
            return " ".repeat((width - text.length()) / 2) + text;
        }
    }

    private record Rule(char ch) implements ILine {
        @Override
        public String render(int width) {
            return String.valueOf(ch).repeat(width);
        }
    }

    protected int width = 100;
    protected int wrapWidth = 80;
    protected int kvKeyWidth = 10;
    protected String kvFormat = makeKvFormat(kvKeyWidth);

    private final List<ILine> lines = new ArrayList<>();

    public PrettyPrinter() {
        this(100);
    }

    public PrettyPrinter(int width) {
        this.width = width;
    }

    private static String makeKvFormat(int keyWidth) {
        return String.format("%%%ds : %%s", keyWidth);
    }

    public PrettyPrinter wrapTo(int wrapWidth) {
        this.wrapWidth = wrapWidth;
        return this;
    }

    public int wrapTo() {
        return wrapWidth;
    }

    public PrettyPrinter spacing(int spacing) {
        return this;
    }

    private PrettyPrinter append(ILine line) {
        lines.add(line);
        return this;
    }

    private PrettyPrinter appendText(String text) {
        return append(new Text(text, false));
    }

    public PrettyPrinter add() {
        return appendText("");
    }

    public PrettyPrinter add(String string) {
        return appendText(string);
    }

    public PrettyPrinter add(String format, Object... args) {
        return appendText(String.format(format, args));
    }

    public PrettyPrinter add(Object[] array) {
        return add(array, "%s");
    }

    public PrettyPrinter add(Object[] array, String format) {
        for (Object element : array) {
            add(format, element);
        }
        return this;
    }

    public PrettyPrinter addIndexed(Object[] array) {
        int indexWidth = String.valueOf(array.length - 1).length();
        String format = "[%" + indexWidth + "d] %s";
        for (int index = 0; index < array.length; index++) {
            add(format, index, array[index]);
        }
        return this;
    }

    public PrettyPrinter addWithIndices(Collection<?> c) {
        return addIndexed(c.toArray());
    }

    public PrettyPrinter add(IPrettyPrintable printable) {
        printable.print(this);
        return this;
    }

    public PrettyPrinter add(Throwable th) {
        return add(th, 4);
    }

    public PrettyPrinter add(Throwable th, int indent) {
        while (th != null) {
            add("%s: %s", th.getClass().getName(), th.getMessage());
            add(th.getStackTrace(), indent);
            th = th.getCause();
        }
        return this;
    }

    public PrettyPrinter add(StackTraceElement[] stackTrace, int indent) {
        String margin = " ".repeat(indent);
        for (StackTraceElement element : stackTrace) {
            add("%s%s", margin, element);
        }
        return this;
    }

    public PrettyPrinter add(Object object) {
        return add(object, 0);
    }

    public PrettyPrinter add(Object object, int indent) {
        return add("%s%s", " ".repeat(indent), object);
    }

    public PrettyPrinter addWrapped(String format, Object... args) {
        return addWrapped(wrapWidth, format, args);
    }

    public PrettyPrinter addWrapped(int width, String format, Object... args) {
        String text = String.format(format, args).replace("\t", "    ");
        int lead = 0;
        while (lead < text.length() && text.charAt(lead) == ' ') {
            lead++;
        }
        String indent = text.substring(0, lead);
        StringBuilder line = new StringBuilder(indent);
        for (String word : text.substring(lead).split(" ")) {
            if (line.length() > indent.length() && line.length() + word.length() + 1 > width) {
                add(line.toString());
                line = new StringBuilder(indent);
            }
            if (line.length() > indent.length()) {
                line.append(' ');
            }
            line.append(word);
        }
        return add(line.toString());
    }

    public PrettyPrinter kv(String key, String format, Object... args) {
        return kv(key, (Object) String.format(format, args));
    }

    public PrettyPrinter kv(String key, Object value) {
        return add(kvFormat, key, value);
    }

    public PrettyPrinter kvWidth(int width) {
        this.kvKeyWidth = width;
        this.kvFormat = makeKvFormat(width);
        return this;
    }

    public PrettyPrinter add(Map<?, ?> map) {
        int keyWidth = 0;
        for (Object key : map.keySet()) {
            keyWidth = Math.max(keyWidth, String.valueOf(key).length());
        }
        String format = makeKvFormat(keyWidth);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            add(format, entry.getKey(), entry.getValue());
        }
        return this;
    }

    public PrettyPrinter hr() {
        return hr('*');
    }

    public PrettyPrinter hr(char ch) {
        return append(new Rule(ch));
    }

    public PrettyPrinter centre() {
        if (!lines.isEmpty() && lines.get(lines.size() - 1) instanceof Text text) {
            lines.set(lines.size() - 1, new Text(text.text(), true));
        }
        return this;
    }

    private int contentWidth() {
        int widest = 0;
        for (ILine line : lines) {
            if (line instanceof Text text) {
                widest = Math.max(widest, text.text().length());
            }
        }
        return Math.max(width, widest + 4);
    }

    private List<String> render() {
        int inner = contentWidth();
        List<String> out = new ArrayList<>();
        String edge = "*".repeat(inner + 4);
        out.add("/" + edge);
        for (ILine line : lines) {
            String text = line.render(inner);
            if (line instanceof Rule rule) {
                out.add("*" + new Rule(rule.ch()).render(inner + 3) + "*");
            } else {
                out.add("*  " + text + " ".repeat(Math.max(0, inner - text.length())) + " *");
            }
        }
        out.add(edge + "/");
        return out;
    }

    public PrettyPrinter trace() {
        return trace(System.err);
    }

    public PrettyPrinter trace(Level level) {
        return log(MixinService.getService().getLogger("mixin"), level);
    }

    public PrettyPrinter trace(PrintStream stream) {
        return add(new Throwable()).print(stream);
    }

    public PrettyPrinter print() {
        return print(System.err);
    }

    public PrettyPrinter print(PrintStream stream) {
        for (String line : render()) {
            stream.println(line);
        }
        return this;
    }

    public PrettyPrinter log(ILogger logger) {
        return log(logger, Level.INFO);
    }

    public PrettyPrinter log(Level level) {
        return log(MixinService.getService().getLogger("mixin"), level);
    }

    public PrettyPrinter log(ILogger logger, Level level) {
        for (String line : render()) {
            logger.log(level, line);
        }
        return this;
    }

    public static void dumpStack() {
        new PrettyPrinter().add(new Throwable("Stack trace")).print(System.err);
    }

    public static void print(Throwable th) {
        new PrettyPrinter().add(th).print(System.err);
    }
}
