package vellum.installer;

import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import vellum.pack.HostPolicy;

public final class Hosts {
    public enum Kind {
        META, VELLUM, MOJANG
    }

    public static final String MOJANG_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    private final HostPolicy meta;
    private final HostPolicy vellum;
    private final HostPolicy mojang;
    private final boolean allowFile;

    public Hosts(HostPolicy meta, HostPolicy vellum, HostPolicy mojang, boolean allowFile) {
        this.meta = meta;
        this.vellum = vellum;
        this.mojang = mojang;
        this.allowFile = allowFile;
    }

    public static Hosts standard() {
        return new Hosts(
                HostPolicy.of(false, "vellummc.github.io"),
                new HostPolicy(Set.of("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com"),
                        Set.of("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com"), false),
                HostPolicy.of(false, "piston-meta.mojang.com", "piston-data.mojang.com", "launchermeta.mojang.com"), false);
    }

    public static Hosts local(String... hosts) {
        return new Hosts(HostPolicy.of(true, hosts), HostPolicy.of(true, hosts), HostPolicy.of(true, hosts), true);
    }

    public static String mojangManifest() {
        String p = System.getProperty("vellum.mojang.manifest");
        if (p == null || p.isBlank()) {
            p = System.getenv("VELLUM_MOJANG_MANIFEST");
        }
        return p == null || p.isBlank() ? MOJANG_MANIFEST : p;
    }

    public static Hosts fromEnvironment() {
        Hosts h = standard();
        String metaBase = Meta.base();
        if (metaBase != null) {
            h = h.overrideMeta(metaBase);
        }
        String manifest = mojangManifest();
        if (!manifest.equals(MOJANG_MANIFEST)) {
            h = h.overrideMojang(manifest);
        }
        return h;
    }

    private static HostPolicy plus(HostPolicy p, URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
            return p;
        }
        Set<String> hosts = new HashSet<>(p.hosts());
        Set<String> redirects = new HashSet<>(p.redirectHosts());
        hosts.add(uri.getHost().toLowerCase(Locale.ROOT));
        redirects.add(uri.getHost().toLowerCase(Locale.ROOT));
        return new HostPolicy(hosts, redirects, p.allowHttp() || scheme.equals("http"));
    }

    private static URI parse(String text) {
        try {
            return new URI(text);
        } catch (java.net.URISyntaxException e) {
            throw new IllegalArgumentException("malformed address: " + text);
        }
    }

    Hosts overrideMeta(String base) {
        URI u = parse(base);
        boolean file = "file".equalsIgnoreCase(u.getScheme());
        return new Hosts(plus(meta, u), plus(vellum, u), mojang, allowFile || file);
    }

    Hosts overrideMojang(String manifest) {
        return new Hosts(meta, vellum, plus(mojang, parse(manifest)), allowFile);
    }

    private HostPolicy policy(Kind kind) {
        return switch (kind) {
            case META -> meta;
            case VELLUM -> vellum;
            case MOJANG -> mojang;
        };
    }

    boolean isFile(String url) {
        return allowFile && url.regionMatches(true, 0, "file:", 0, 5);
    }

    public URI check(Kind kind, String url) {
        if (isFile(url)) {
            return parse(url);
        }
        return policy(kind).check(url);
    }

    public URI checkRedirect(Kind kind, String url) {
        return policy(kind).checkRedirect(url);
    }
}
