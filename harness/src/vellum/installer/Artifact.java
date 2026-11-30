package vellum.installer;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public record Artifact(String name, String url, String sha1, String sha256, long size) {
    static final long MAX_SIZE = 256L << 20;
    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    static Artifact parse(Map<String, Object> o, String where) {
        String name = Js.str(o, "name", true, where);
        if (!Meta.SAFE_FILE.matcher(name).matches()) {
            throw new IllegalArgumentException(where + ": bad file name \"" + name + "\"");
        }
        String url = Js.str(o, "url", true, where);
        String sha1 = Js.str(o, "sha1", true, where).toLowerCase(Locale.ROOT);
        String sha256 = Js.str(o, "sha256", true, where).toLowerCase(Locale.ROOT);
        if (!SHA1.matcher(sha1).matches() || !SHA256.matcher(sha256).matches()) {
            throw new IllegalArgumentException(where + ": bad hash");
        }
        long size = Js.num(o, "size", -1, where);
        if (size <= 0 || size > MAX_SIZE) {
            throw new IllegalArgumentException(where + ": bad size " + size);
        }
        return new Artifact(name, url, sha1, sha256, size);
    }
}
