package vellum.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class Meta {
    public static final String DEFAULT_BASE = "https://vellummc.github.io/meta";
    static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*");
    static final Pattern SAFE_FILE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*");
    static final long MAX_BYTES = 4L << 20;

    public record Entry(String version, String type, String releaseTime, List<String> minecraft, Artifact client, Artifact server,
            String prism) {
        public boolean prerelease() {
            return !type.equals("release");
        }
    }

    private final List<Entry> versions;
    private final String latestRelease;
    private final String latestPrerelease;

    Meta(List<Entry> versions, String latestRelease, String latestPrerelease) {
        this.versions = List.copyOf(versions);
        this.latestRelease = latestRelease;
        this.latestPrerelease = latestPrerelease;
    }

    public static String base() {
        String p = System.getProperty("vellum.meta");
        if (p == null || p.isBlank()) {
            p = System.getenv("VELLUM_META");
        }
        return p == null || p.isBlank() ? null : p;
    }

    public static String versionsUrl(String base) {
        String b = base == null ? DEFAULT_BASE : base;
        return (b.endsWith("/") ? b.substring(0, b.length() - 1) : b) + "/v1/versions.json";
    }

    public static Meta fetch(Hosts hosts, String base, String userAgent) throws IOException {
        byte[] data = Download.bytes(hosts, Hosts.Kind.META, versionsUrl(base), MAX_BYTES, userAgent);
        try {
            return parse(new String(data, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new IOException("version list is not usable: " + e.getMessage(), e);
        }
    }

    public static Meta parse(String json) {
        String w = "version list";
        Map<String, Object> root = Js.parseObject(json, w);
        if (Js.num(root, "formatVersion", -1, w) != 1) {
            throw new IllegalArgumentException(w + ": unsupported formatVersion");
        }
        Map<String, Object> latest = Js.obj(root, "latest", false, w);
        List<Entry> out = new ArrayList<>();
        for (Object o : Js.arr(root, "versions", true, w)) {
            Map<String, Object> v = Js.element(o, "version entry");
            String version = Js.str(v, "version", true, "version entry");
            String where = "version " + version;
            if (!SAFE_ID.matcher(version).matches()) {
                throw new IllegalArgumentException(where + ": bad version");
            }
            String type = Js.str(v, "type", true, where);
            List<String> mc = new ArrayList<>();
            for (Object m : Js.arr(v, "minecraft", true, where)) {
                if (!(m instanceof String s) || !SAFE_ID.matcher(s).matches()) {
                    throw new IllegalArgumentException(where + ": bad Minecraft version");
                }
                mc.add(s);
            }
            if (mc.isEmpty()) {
                throw new IllegalArgumentException(where + ": no Minecraft versions");
            }
            Artifact client = Artifact.parse(Js.obj(v, "client", true, where), where + " client");
            Artifact server = Artifact.parse(Js.obj(v, "server", true, where), where + " server");
            out.add(new Entry(version, type, Js.str(v, "releaseTime", false, where), mc, client, server, Js.str(v, "prism", false, where)));
        }
        return new Meta(out, Js.str(latest, "release", false, w), Js.str(latest, "prerelease", false, w));
    }

    public List<Entry> all() {
        return versions;
    }

    public List<Entry> list(boolean prereleases) {
        return versions.stream().filter(e -> prereleases || !e.prerelease()).toList();
    }

    public Entry find(String version) {
        for (Entry e : versions) {
            if (e.version().equals(version)) {
                return e;
            }
        }
        return null;
    }

    public Entry preferred(boolean prereleases) {
        Entry e = latestRelease.isEmpty() ? null : find(latestRelease);
        if (e == null && prereleases && !latestPrerelease.isEmpty()) {
            e = find(latestPrerelease);
        }
        if (e == null) {
            List<Entry> l = list(prereleases);
            e = l.isEmpty() ? null : l.get(0);
        }
        return e;
    }
}
