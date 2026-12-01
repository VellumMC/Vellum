package vellum.pack;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.loader.vellum.JSONParser;

public final class Modrinth {
    public static final String DEFAULT_BASE = "https://api.modrinth.com/v2";
    public static final long MAX_RESPONSE = 8L << 20;
    public static final long MAX_PACK_BYTES = 2L << 30;
    static final Set<String> PROJECT_TYPES = Set.of("modpack", "mod", "resourcepack", "shader", "plugin", "datapack");

    public record Hit(String projectId, String slug, String title, String description, String author, long downloads,
            String iconUrl, String projectType, List<String> categories, List<String> versions) {
    }

    public record SearchResult(List<Hit> hits, long total, int offset, int limit) {
    }

    public record VersionFile(String url, String filename, boolean primary, long size, String sha1, String sha512) {
    }

    public record Version(String id, String projectId, String name, String versionNumber, String versionType,
            List<String> loaders, List<String> gameVersions, String datePublished, List<VersionFile> files) {
        public VersionFile primaryFile() {
            for (VersionFile f : files) {
                if (f.primary()) {
                    return f;
                }
            }
            if (files.isEmpty()) {
                throw new IllegalStateException("version " + id + " has no files");
            }
            return files.get(0);
        }
    }

    private final String base;
    private final String userAgent;

    public Modrinth(String baseUrl, String loaderVersion) {
        String b = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        URI u = URI.create(b);
        if (u.getHost() == null || !("https".equals(u.getScheme()) || "http".equals(u.getScheme()))) {
            throw new IllegalArgumentException("bad api base url: " + baseUrl);
        }
        if (!loaderVersion.matches("[0-9A-Za-z._+-]{1,32}")) {
            throw new IllegalArgumentException("bad version string for the user agent");
        }
        this.base = b;
        this.userAgent = "vellum-loader/" + loaderVersion;
    }

    public String userAgent() {
        return userAgent;
    }

    public SearchResult search(String query, String loader, String minecraft, String projectType, int limit, int offset)
            throws IOException {
        return search(query, loader, minecraft, projectType, List.of(), "relevance", limit, offset);
    }

    static final Set<String> INDEXES = Set.of("relevance", "downloads", "follows", "newest", "updated");

    /** categories are all required; index is one of relevance, downloads, follows, newest, updated. */
    public SearchResult search(String query, String loader, String minecraft, String projectType, List<String> categories, String index,
            int limit, int offset) throws IOException {
        if (!INDEXES.contains(index)) {
            throw new IllegalArgumentException("unknown sort " + index);
        }
        if (!PROJECT_TYPES.contains(projectType)) {
            throw new IllegalArgumentException("unknown project type " + projectType);
        }
        List<String> facets = new ArrayList<>();
        facets.add("[\"project_type:" + projectType + "\"]");
        if (loader != null && !loader.isEmpty()) {
            facets.add("[\"categories:" + token(loader) + "\"]");
        }
        if (minecraft != null && !minecraft.isEmpty()) {
            facets.add("[\"versions:" + token(minecraft) + "\"]");
        }
        for (String c : categories) {
            facets.add("[\"categories:" + token(c) + "\"]");
        }
        int lim = Math.max(1, Math.min(100, limit));
        String path = "/search?query=" + enc(query == null ? "" : query) + "&facets=" + enc("[" + String.join(",", facets) + "]")
                + "&index=" + index + "&limit=" + lim + "&offset=" + Math.max(0, offset);
        Map<String, Object> root = getObject(path);
        List<Hit> hits = new ArrayList<>();
        try {
            for (Object o : Json.array(root, "hits", true, "search response")) {
                Map<String, Object> h = Json.element(o, "search hit");
                hits.add(new Hit(Json.string(h, "project_id", true, "search hit"), Json.string(h, "slug", false, "hit"),
                        Json.string(h, "title", true, "search hit"), Json.string(h, "description", false, "hit"),
                        Json.string(h, "author", false, "hit"), Json.number(h, "downloads", 0, "hit"),
                        Json.string(h, "icon_url", false, "hit"), Json.string(h, "project_type", false, "hit"),
                        Json.strings(h, "categories", "hit"), Json.strings(h, "versions", "hit")));
            }
            return new SearchResult(List.copyOf(hits), Json.number(root, "total_hits", hits.size(), "search response"),
                    (int) Json.number(root, "offset", offset, "search response"), (int) Json.number(root, "limit", lim, "search response"));
        } catch (IllegalArgumentException e) {
            throw new IOException("unexpected search response: " + e.getMessage(), e);
        }
    }

    public List<Version> versions(String project, String loader, String minecraft) throws IOException {
        StringBuilder path = new StringBuilder("/project/").append(id(project)).append("/version");
        String sep = "?";
        if (loader != null && !loader.isEmpty()) {
            path.append(sep).append("loaders=").append(enc("[\"" + token(loader) + "\"]"));
            sep = "&";
        }
        if (minecraft != null && !minecraft.isEmpty()) {
            path.append(sep).append("game_versions=").append(enc("[\"" + token(minecraft) + "\"]"));
        }
        Object root = get(path.toString());
        if (!(root instanceof List<?> list)) {
            throw new IOException("unexpected version list response: not an array");
        }
        List<Version> out = new ArrayList<>();
        for (Object o : list) {
            out.add(version(o));
        }
        return List.copyOf(out);
    }

    /** The ids of the projects whose files have these sha1 hashes, found with one request. */
    public Set<String> projectsOf(java.util.Collection<String> sha1) throws IOException {
        Set<String> out = new java.util.LinkedHashSet<>();
        if (sha1.isEmpty()) {
            return out;
        }
        for (String h : sha1) {
            if (!h.matches("[0-9a-f]{40}")) {
                throw new IllegalArgumentException("not a sha1: " + h);
            }
        }
        String body = "{\"algorithm\":\"sha1\",\"hashes\":[\"" + String.join("\",\"", sha1) + "\"]}";
        var c = (java.net.HttpURLConnection) URI.create(base + "/version_files").toURL().openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(Http.CONNECT_MILLIS);
        c.setReadTimeout(Http.READ_MILLIS);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", userAgent);
        c.setRequestProperty("Content-Type", "application/json");
        try (var os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("modrinth answered " + code + " for the installed mods");
        }
        try (InputStream in = c.getInputStream()) {
            Object root = JSONParser.parse(new String(Http.readLimited(in, MAX_RESPONSE, () -> false), StandardCharsets.UTF_8));
            if (root instanceof Map<?, ?> m) {
                for (Object v : m.values()) {
                    if (v instanceof Map<?, ?> version && version.get("project_id") instanceof String pid) {
                        out.add(pid);
                    }
                }
            }
        } finally {
            c.disconnect();
        }
        return out;
    }

    /** The project ids a version needs, from its required dependencies. */
    public List<String> requiredProjects(String versionId) throws IOException {
        List<String> out = new ArrayList<>();
        if (getObject("/version/" + id(versionId)).get("dependencies") instanceof List<?> deps) {
            for (Object d : deps) {
                if (d instanceof Map<?, ?> m && "required".equals(m.get("dependency_type")) && m.get("project_id") instanceof String pid
                        && pid.matches("[A-Za-z0-9]{1,16}")) {
                    out.add(pid);
                }
            }
        }
        return out;
    }

    /** The slug and title of a project. */
    public String[] describe(String projectId) throws IOException {
        Map<String, Object> o = getObject("/project/" + id(projectId));
        return new String[]{String.valueOf(o.getOrDefault("slug", projectId)), String.valueOf(o.getOrDefault("title", projectId))};
    }

    public Version version(String versionId) throws IOException {
        return version(getObject("/version/" + id(versionId)));
    }

    private static Version version(Object o) throws IOException {
        try {
            Map<String, Object> v = Json.element(o, "version");
            List<VersionFile> files = new ArrayList<>();
            for (Object fo : Json.array(v, "files", true, "version")) {
                Map<String, Object> f = Json.element(fo, "version file");
                Map<String, Object> hashes = Json.object(f, "hashes", false, "version file");
                files.add(new VersionFile(Json.string(f, "url", true, "version file"),
                        Json.string(f, "filename", true, "version file"), Json.bool(f, "primary", false),
                        Json.number(f, "size", -1, "version file"), Json.string(hashes, "sha1", false, "hashes"),
                        Json.string(hashes, "sha512", false, "hashes")));
            }
            return new Version(Json.string(v, "id", true, "version"), Json.string(v, "project_id", true, "version"),
                    Json.string(v, "name", false, "version"), Json.string(v, "version_number", false, "version"),
                    Json.string(v, "version_type", false, "version"), Json.strings(v, "loaders", "version"),
                    Json.strings(v, "game_versions", "version"), Json.string(v, "date_published", false, "version"),
                    List.copyOf(files));
        } catch (IllegalArgumentException e) {
            throw new IOException("unexpected version response: " + e.getMessage(), e);
        }
    }

    public Path downloadPack(VersionFile file, Path dest, HostPolicy hosts, AtomicBoolean cancel) throws IOException {
        if (file.size() < 0 || file.size() > MAX_PACK_BYTES) {
            throw new IOException("file size " + file.size() + " is out of range");
        }
        if (file.sha512().length() != 128) {
            throw new IOException("the version does not offer a sha512 to verify against");
        }
        URI uri;
        try {
            uri = hosts.check(file.url());
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        Files.createDirectories(dest.toAbsolutePath().getParent());
        Path part = dest.resolveSibling(dest.getFileName() + ".part");
        var c = Http.connect(uri, hosts, userAgent);
        try (InputStream in = c.getInputStream(); var out = Files.newOutputStream(part)) {
            MessageDigest d = MessageDigest.getInstance("SHA-512");
            byte[] buf = new byte[32768];
            long size = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancel.get()) {
                    throw new PackInstaller.Cancelled();
                }
                size += n;
                if (size > file.size()) {
                    throw new IOException(file.filename() + " is larger than the " + file.size() + " bytes announced");
                }
                d.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            if (size != file.size()) {
                throw new IOException(file.filename() + " is " + size + " bytes, expected " + file.size());
            }
            if (!HexFormat.of().formatHex(d.digest()).equalsIgnoreCase(file.sha512())) {
                throw new IOException(file.filename() + " does not match its sha512");
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(part);
            throw e;
        } finally {
            c.disconnect();
        }
        Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING);
        return dest;
    }

    private Map<String, Object> getObject(String path) throws IOException {
        Object o = get(path);
        if (!(o instanceof Map)) {
            throw new IOException("unexpected response for " + path.split("\\?")[0] + ": not an object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) o;
        return m;
    }

    private Object get(String path) throws IOException {
        URI uri = URI.create(base + path);
        var c = Http.connect(uri, null, userAgent);
        try (InputStream in = c.getInputStream()) {
            String text = new String(Http.readLimited(in, MAX_RESPONSE, () -> false), StandardCharsets.UTF_8);
            try {
                return JSONParser.parse(text);
            } catch (RuntimeException e) {
                throw new IOException("modrinth answered with invalid JSON for " + path.split("\\?")[0] + ": " + e.getMessage(), e);
            }
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String token(String s) {
        if (!s.matches("[0-9A-Za-z._+-]{1,64}")) {
            throw new IllegalArgumentException("bad filter value " + s);
        }
        return s;
    }

    private static String id(String s) {
        if (!s.matches("[0-9A-Za-z_.-]{1,64}")) {
            throw new IllegalArgumentException("bad project or version id " + s);
        }
        return s;
    }
}
