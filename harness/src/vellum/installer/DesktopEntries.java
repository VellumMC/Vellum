package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class DesktopEntries {
    public record Entry(Path file, String name, String exec, String icon, String categories) {
        public List<String> args(Path home) {
            return execArgs(exec, home);
        }

        public String program(Path home) {
            List<String> a = args(home);
            return a.isEmpty() ? null : a.get(0);
        }

        public String dataDir(Path home) {
            return PrismProcs.dataArg(args(home));
        }

        public boolean flatpak(Path home) {
            List<String> a = args(home);
            return a.size() >= 3 && fileNameOf(a.get(0)).equals("flatpak") && a.contains(PrismLocator.FLATPAK_ID);
        }
    }

    private DesktopEntries() {
    }

    static String fileNameOf(String s) {
        return PrismProcs.fileName(s);
    }

    public static Entry parse(Path file, String text) {
        String name = "";
        String exec = "";
        String icon = "";
        String cats = "";
        boolean main = false;
        for (String raw : text.split("\\R")) {
            String l = raw.strip();
            if (l.startsWith("[")) {
                main = l.equals("[Desktop Entry]");
                continue;
            }
            if (!main || l.startsWith("#")) {
                continue;
            }
            int eq = l.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = l.substring(0, eq).strip();
            String v = l.substring(eq + 1).strip();
            switch (k) {
                case "Name" -> name = v;
                case "Exec" -> exec = v;
                case "Icon" -> icon = v;
                case "Categories" -> cats = v;
                default -> {
                }
            }
        }
        return new Entry(file, name, exec, icon, cats);
    }

    public static List<String> execArgs(String exec, Path home) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        boolean any = false;
        for (int i = 0; i < exec.length(); i++) {
            char c = exec.charAt(i);
            if (q) {
                if (c == '\\' && i + 2 < exec.length() && exec.charAt(i + 1) == '\\') {
                    cur.append(exec.charAt(i + 2));
                    i += 2;
                } else if (c == '\\' && i + 1 < exec.length()) {
                    cur.append(exec.charAt(++i));
                } else if (c == '"') {
                    q = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                q = true;
                any = true;
            } else if (c == '\'' ) {
                int end = exec.indexOf('\'', i + 1);
                if (end > i) {
                    cur.append(exec, i + 1, end);
                    i = end;
                    any = true;
                } else {
                    cur.append(c);
                }
            } else if (Character.isWhitespace(c)) {
                if (any || cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    any = false;
                }
            } else {
                cur.append(c);
            }
        }
        if (any || cur.length() > 0) {
            out.add(cur.toString());
        }
        List<String> clean = new ArrayList<>();
        for (String a : out) {
            if (a.matches("%[a-zA-Z]")) {
                continue;
            }
            clean.add(expand(a, home));
        }
        int i = 0;
        if (!clean.isEmpty() && fileNameOf(clean.get(0)).equals("env")) {
            i = 1;
            while (i < clean.size() && clean.get(i).matches("[A-Za-z_][A-Za-z0-9_]*=.*")) {
                i++;
            }
        }
        while (i < clean.size() && clean.get(i).matches("[A-Za-z_][A-Za-z0-9_]*=.*") && !clean.get(i).startsWith("/")) {
            i++;
        }
        return new ArrayList<>(clean.subList(i, clean.size()));
    }

    static String expand(String a, Path home) {
        String h = home == null ? "" : home.toString();
        if (a.equals("~")) {
            return h;
        }
        if (a.startsWith("~/")) {
            return h + a.substring(1);
        }
        return a.replace("$HOME", h).replace("${HOME}", h);
    }

    public static boolean mentionsPrism(Entry e) {
        return e.name().toLowerCase(Locale.ROOT).contains("prism") || e.file().getFileName().toString().toLowerCase(Locale.ROOT).contains("prism");
    }

    public static List<Entry> read(List<Path> dirs) {
        List<Entry> out = new ArrayList<>();
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> s = Files.list(dir)) {
                for (Path f : (Iterable<Path>) s.sorted()::iterator) {
                    if (f.getFileName().toString().endsWith(".desktop") && Files.isRegularFile(f)) {
                        try {
                            Entry e = parse(f, Files.readString(f, StandardCharsets.UTF_8));
                            if (mentionsPrism(e)) {
                                out.add(e);
                            }
                        } catch (IOException | RuntimeException ignored) {
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return out;
    }

    public static String quoteExec(String path) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : path.toCharArray()) {
            if (c == '\\') {
                sb.append("\\\\\\\\");
            } else if (c == '"' || c == '`' || c == '$') {
                sb.append("\\\\").append(c);
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
