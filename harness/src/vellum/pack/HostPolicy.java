package vellum.pack;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

public record HostPolicy(Set<String> hosts, Set<String> redirectHosts, boolean allowHttp) {
    public static final HostPolicy MODRINTH = new HostPolicy(
            Set.of("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com"),
            Set.of("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com", "objects.githubusercontent.com",
                    "release-assets.githubusercontent.com"),
            false);

    public static HostPolicy of(boolean allowHttp, String... hosts) {
        Set<String> set = Set.of(hosts);
        return new HostPolicy(set, set, allowHttp);
    }

    public URI check(String url) {
        return check(url, hosts);
    }

    public URI checkRedirect(String url) {
        return check(url, redirectHosts);
    }

    private URI check(String url, Set<String> allowed) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (java.net.URISyntaxException e) {
            throw new IllegalArgumentException("malformed url: " + url);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !(allowHttp && scheme.equals("http"))) {
            throw new IllegalArgumentException("url must use https: " + url);
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("url must not carry credentials: " + url);
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!allowed.contains(host)) {
            throw new IllegalArgumentException("download host not allowed: " + (host.isEmpty() ? url : host));
        }
        return uri;
    }
}
