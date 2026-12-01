package vellum.auto;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ServerLabel(String loader, String name, String version) {
    static final List<String> KNOWN = List.of("neoforge", "forge", "fabric", "quilt", "vellum", "purpur", "leaf", "paper", "spigot", "bukkit",
            "sponge", "cuberite", "glowstone", "minestom");
    static final Pattern VERSION = Pattern.compile("\\d+(?:\\.\\d+)+(?:[-\\w.]*)?");
    static final Pattern PLAIN = Pattern.compile("\\d+(?:\\.\\d+)+(?:[ -](?:snapshot|pre-release|release candidate|pre|rc)(?:[ -]?\\d+)?)?|\\d\\dw\\d\\d[a-z]",
            Pattern.CASE_INSENSITIVE);
    static final int MAX_NAME = 32;

    // The brand a server sent on an earlier join says more than the free text in its status reply.
    public static ServerLabel of(String versionName, String brand) {
        String v = clean(versionName);
        String b = clean(brand);
        Matcher m = VERSION.matcher(v);
        boolean plain = PLAIN.matcher(v).matches();
        String version = plain ? v : m.find() ? m.group() : "";
        String loader = known(b);
        if (loader == null) {
            loader = known(v);
        }
        if (loader == null && (b.equalsIgnoreCase("vanilla") || b.isEmpty() && plain)) {
            loader = "vanilla";
        }
        if (loader != null) {
            return new ServerLabel(loader, loader, version.isEmpty() ? v : version);
        }
        String rest = version.isEmpty() ? v : v.replace(version, " ").replaceAll("\\(\\s*\\)", " ").replaceAll("\\s+", " ").strip();
        String name = b.isEmpty() ? rest : b;
        if (name.isEmpty()) {
            name = "unknown";
        }
        return new ServerLabel("other", name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name, version);
    }

    public String text() {
        return version.isEmpty() ? name : name + " (" + version + ")";
    }

    static String clean(String s) {
        return s == null ? "" : s.replaceAll("§.", "").replaceAll("\\p{Cntrl}", " ").strip();
    }

    static String known(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String k : KNOWN) {
            if (lower.contains(k)) {
                return k;
            }
        }
        return null;
    }
}
