import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.util.PrettyPrinter;

public class MixinApiPrinterTest {
    static List<String> lines(PrettyPrinter printer) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        printer.print(new PrintStream(bytes, true));
        return bytes.toString().lines().toList();
    }

    static boolean has(List<String> lines, String text) {
        return lines.stream().anyMatch(l -> l.contains(text));
    }

    public static void main(String[] args) {
        MixinTestSupport.run("boxed output", () -> {
            List<String> out = lines(new PrettyPrinter(40).add("hello").hr('-').add("%s and %d", "a", 3));
            MixinTestSupport.check("first line opens box", out.get(0).startsWith("/*"));
            MixinTestSupport.check("last line closes box", out.get(out.size() - 1).endsWith("*/"));
            MixinTestSupport.check("text line", has(out, "hello"));
            MixinTestSupport.check("formatted line", has(out, "a and 3"));
            MixinTestSupport.check("rule line", has(out, "-----"));
            MixinTestSupport.eq("all lines equally wide", 1L, out.stream().mapToInt(String::length).distinct().count());
            return null;
        });

        MixinTestSupport.run("wide text grows the box", () -> {
            List<String> out = lines(new PrettyPrinter(20).add("x".repeat(60)));
            MixinTestSupport.check("text kept whole", has(out, "x".repeat(60)));
            MixinTestSupport.eq("still rectangular", 1L, out.stream().mapToInt(String::length).distinct().count());
            return null;
        });

        MixinTestSupport.run("key value", () -> {
            List<String> out = lines(new PrettyPrinter().kvWidth(6).kv("key", "value").kv("n", "%d%%", 5).kv("o", 7));
            MixinTestSupport.check("padded key", has(out, "   key : value"));
            MixinTestSupport.check("formatted value", has(out, "     n : 5%"));
            MixinTestSupport.check("object value", has(out, "     o : 7"));
            Map<String, Integer> map = new LinkedHashMap<>();
            map.put("a", 1);
            map.put("bbb", 2);
            List<String> m = lines(new PrettyPrinter().add(map));
            MixinTestSupport.check("map keys aligned", has(m, "  a : 1") && has(m, "bbb : 2"));
            return null;
        });

        MixinTestSupport.run("collections and throwables", () -> {
            List<String> out = lines(new PrettyPrinter().addIndexed(new Object[]{"x", "y", "z"}));
            MixinTestSupport.check("indexed", has(out, "[0] x") && has(out, "[2] z"));
            out = lines(new PrettyPrinter().addWithIndices(List.of("p", "q")));
            MixinTestSupport.check("indices of collection", has(out, "[1] q"));
            out = lines(new PrettyPrinter().add(new IllegalStateException("boom", new RuntimeException("inner"))));
            MixinTestSupport.check("exception line", has(out, "java.lang.IllegalStateException: boom"));
            MixinTestSupport.check("cause line", has(out, "java.lang.RuntimeException: inner"));
            MixinTestSupport.check("stack frames", has(out, "MixinApiPrinterTest.main"));
            out = lines(new PrettyPrinter().add((PrettyPrinter.IPrettyPrintable) p -> p.add("from printable")));
            MixinTestSupport.check("printable", has(out, "from printable"));
            out = lines(new PrettyPrinter().add(new Object[]{1, 2}, "<%s>"));
            MixinTestSupport.check("array with format", has(out, "<1>") && has(out, "<2>"));
            return null;
        });

        MixinTestSupport.run("wrapping and centring", () -> {
            List<String> out = lines(new PrettyPrinter(60).wrapTo(20).addWrapped("one two three four five six seven eight nine ten"));
            MixinTestSupport.check("wrapped into several lines", out.size() > 4);
            MixinTestSupport.check("no wrapped line over width", out.stream().filter(l -> l.contains("*  ") && !l.startsWith("/"))
                    .allMatch(l -> l.substring(3, l.length() - 2).stripTrailing().length() <= 20));
            List<String> centred = lines(new PrettyPrinter(30).add("mid").centre());
            String line = centred.stream().filter(l -> l.contains("mid")).findFirst().orElseThrow();
            MixinTestSupport.check("centred has leading spaces", line.indexOf("mid") > 8);
            return null;
        });

        System.exit(MixinTestSupport.finish());
    }
}
