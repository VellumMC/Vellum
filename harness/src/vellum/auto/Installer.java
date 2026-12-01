package vellum.auto;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.fabricmc.loader.vellum.JSONParser;

public final class Installer {
    private Installer() {
    }

    public record Plan(Manifest manifest, List<Manifest.Entry> download, List<String> remove) {
        public boolean upToDate() {
            return download.isEmpty() && remove.isEmpty();
        }

        public long bytes() {
            long t = 0;
            for (Manifest.Entry e : download) {
                t += e.size();
            }
            return t;
        }
    }

    public record Result(int downloaded, int removed, long bytes) {
    }

    static byte[] fetch(String host, int port, String path, long limit) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create("http://" + hostPart(host) + ":" + port + path).toURL().openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) {
            throw new IOException("server answered " + c.getResponseCode() + " for " + path);
        }
        try (InputStream in = c.getInputStream()) {
            byte[] data = in.readNBytes((int) Math.min(limit + 1, Integer.MAX_VALUE));
            if (data.length > limit) {
                throw new IOException("response too large for " + path);
            }
            return data;
        }
    }

    static String hostPart(String host) {
        return host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
    }

    public static Manifest fetchManifest(String host, int port, String expectedHash, AutoConfig cfg) throws IOException {
        byte[] json = fetch(host, port, "/vellum/manifest.json", 1 << 20);
        if (!Manifest.sha256(json).equals(expectedHash)) {
            throw new IOException("manifest does not match the hash offered at login");
        }
        try {
            return Manifest.parse(json, cfg);
        } catch (RuntimeException e) {
            throw new IOException("bad manifest: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, String> installed(Path profile) {
        Map<String, String> out = new HashMap<>();
        Path f = profile.resolve("installed.json");
        if (Files.isRegularFile(f)) {
            try {
                Map<String, Object> root = JSONParser.parseObject(Files.readString(f));
                if (root.get("files") instanceof Map<?, ?> files) {
                    for (var e : ((Map<String, Object>) files).entrySet()) {
                        out.put(e.getKey(), String.valueOf(e.getValue()));
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public static Plan plan(Manifest wanted, Path profile) {
        Map<String, String> have = installed(profile);
        Path mods = profile.resolve("mods");
        List<Manifest.Entry> download = new ArrayList<>();
        List<String> keep = new ArrayList<>();
        for (Manifest.Entry e : wanted.entries()) {
            keep.add(e.name());
            Path at = Manifest.isPack(e.name()) ? profile.resolve("source").resolve(e.name()) : mods.resolve(e.name());
            if (!e.sha256().equals(have.get(e.name())) || !Files.isRegularFile(at)) {
                download.add(e);
            }
        }
        List<String> remove = new ArrayList<>();
        for (String n : have.keySet()) {
            if (!keep.contains(n) && Manifest.validName(n)) {
                remove.add(n);
            }
        }
        return new Plan(wanted, download, remove);
    }

    public static Result install(String host, int port, Plan plan, Path profile, Consumer<String> progress) throws IOException {
        Path mods = profile.resolve("mods");
        Files.createDirectories(mods);
        Path tmp = profile.resolve("tmp");
        Files.createDirectories(tmp);
        Map<String, String> state = installed(profile);
        long bytes = 0;
        int done = 0;
        for (Manifest.Entry e : plan.download()) {
            progress.accept("Downloading " + e.name() + " (" + (++done) + "/" + plan.download().size() + ")");
            byte[] data = fetch(host, port, "/vellum/files/" + e.sha256(), e.size());
            if (data.length != e.size() || !Manifest.sha256(data).equals(e.sha256())) {
                throw new IOException(e.name() + " does not match the manifest");
            }
            Path part = tmp.resolve(e.sha256() + ".part");
            Files.write(part, data);
            Path to = Manifest.isPack(e.name()) ? profile.resolve("source").resolve(e.name()) : mods.resolve(e.name());
            Files.createDirectories(to.getParent());
            Files.move(part, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            if (Manifest.isPack(e.name())) {
                importPack(profile, to, progress);
            }
            state.put(e.name(), e.sha256());
            bytes += data.length;
        }
        for (String n : plan.remove()) {
            if (Manifest.isPack(n)) {
                vellum.pack.PackImport.clear(profile);
                Files.deleteIfExists(profile.resolve("source").resolve(n));
            } else {
                Files.deleteIfExists(mods.resolve(n));
            }
            state.remove(n);
        }
        StringBuilder sb = new StringBuilder("{\"manifest\":\"").append(plan.manifest().hash()).append("\",\"files\":{");
        boolean first = true;
        for (String n : plan.manifest().entries().stream().map(Manifest.Entry::name).toList()) {
            sb.append(first ? "" : ",").append('"').append(n).append("\":\"").append(state.get(n)).append('"');
            first = false;
        }
        Files.writeString(profile.resolve("installed.json"), sb.append("}}").toString(), StandardCharsets.UTF_8);
        return new Result(plan.download().size(), plan.remove().size(), bytes);
    }

    static void importPack(Path profile, Path file, Consumer<String> progress) throws IOException {
        vellum.pack.PackImport.clear(profile);
        vellum.pack.PackImport.Result r = vellum.pack.PackImport.importFile(file, profile.getParent(), profile.getFileName().toString(),
                (message, fraction) -> progress.accept(message), new java.util.concurrent.atomic.AtomicBoolean());
        for (String note : r.notes()) {
            progress.accept(note);
        }
    }

    public static String installedManifest(Path profile) {
        Path f = profile.resolve("installed.json");
        try {
            return Files.isRegularFile(f) && JSONParser.parseObject(Files.readString(f)).get("manifest") instanceof String s ? s : "";
        } catch (Exception e) {
            return "";
        }
    }
}
