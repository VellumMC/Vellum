package vellum.pack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.vellum.JSONParser;
import vellum.auto.Packs;

/** Turns a .mrpack, or a Prism or CurseForge .zip, into a pack folder under .vellum/packs. */
public final class PackImport {
    private PackImport() {
    }

    public enum Kind {
        MODRINTH, PRISM, CURSEFORGE
    }

    public record Result(String id, Path dir, String name, Kind kind, int files, List<String> notes) {
    }

    static final Set<String> USABLE = Set.of("fabric", "quilt", "vellum");

    public static Kind kind(Path file) throws IOException {
        try (ZipFile zf = new ZipFile(file.toFile())) {
            if (zf.getEntry("modrinth.index.json") != null) {
                return Kind.MODRINTH;
            }
            if (zf.getEntry("mmc-pack.json") != null) {
                return Kind.PRISM;
            }
            if (zf.getEntry("manifest.json") != null) {
                return Kind.CURSEFORGE;
            }
        } catch (java.util.zip.ZipException e) {
            throw new IOException(file.getFileName() + " is not a zip file");
        }
        throw new IOException(file.getFileName() + " is not a modpack: no modrinth.index.json, mmc-pack.json or manifest.json");
    }

    /** Imports into root/id, or into root/(a name derived from the pack) when id is null. */
    public static Result importFile(Path file, Path root, String id, PackInstaller.Progress progress, AtomicBoolean cancel) throws IOException {
        Kind kind = kind(file);
        try {
            return switch (kind) {
                case MODRINTH -> modrinth(file, root, id, progress, cancel);
                case PRISM -> prism(file, root, id);
                case CURSEFORGE -> curseforge(file, root, id);
            };
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    static Result modrinth(Path file, Path root, String id, PackInstaller.Progress progress, AtomicBoolean cancel) throws IOException {
        Mrpack pack = Mrpack.open(file, HostPolicy.MODRINTH);
        if (!pack.loader().isEmpty() && !USABLE.contains(pack.loader())) {
            throw new IOException(pack.name() + " is made for " + pack.loader() + ", Vellum loads Fabric mods");
        }
        String use = id != null ? id : PackInstaller.idFor(pack.name(), pack.versionId());
        PackInstaller.Result r = new PackInstaller(root, HostPolicy.MODRINTH, "Vellum").install(pack, Mrpack.Side.CLIENT, PackInstaller.Source.NONE,
                use, progress, cancel);
        return new Result(r.id(), r.dir(), pack.name(), Kind.MODRINTH, r.downloaded() + r.overrides(), List.of());
    }

    @SuppressWarnings("unchecked")
    static Result prism(Path file, Path root, String id) throws IOException {
        Map<String, Object> mmc;
        String name = file.getFileName().toString().replaceFirst("\\.zip$", "");
        try (ZipFile zf = new ZipFile(file.toFile())) {
            mmc = JSONParser.parseObject(text(zf, "mmc-pack.json", 1 << 20));
            if (zf.getEntry("instance.cfg") != null) {
                for (String line : text(zf, "instance.cfg", 1 << 20).split("\n")) {
                    if (line.startsWith("name=") && line.length() > 5) {
                        name = line.substring(5).trim();
                    }
                }
            }
        }
        String loader = "";
        String minecraft = "";
        if (mmc.get("components") instanceof List<?> comps) {
            for (Object o : comps) {
                if (o instanceof Map<?, ?> c) {
                    String uid = String.valueOf(c.get("uid"));
                    String version = String.valueOf(c.get("version"));
                    switch (uid) {
                        case "net.minecraft" -> minecraft = version;
                        case "net.fabricmc.fabric-loader" -> loader = "fabric";
                        case "org.quiltmc.quilt-loader" -> loader = "quilt";
                        case "net.vellum" -> loader = "vellum";
                        case "net.minecraftforge" -> loader = loader.isEmpty() ? "forge" : loader;
                        case "net.neoforged" -> loader = loader.isEmpty() ? "neoforge" : loader;
                        default -> {
                        }
                    }
                }
            }
        }
        requireUsable(name, loader);
        return extract(file, root, id, name, Kind.PRISM, loader, minecraft, List.of(".minecraft/", "minecraft/"), List.of());
    }

    @SuppressWarnings("unchecked")
    static Result curseforge(Path file, Path root, String id) throws IOException {
        Map<String, Object> manifest;
        try (ZipFile zf = new ZipFile(file.toFile())) {
            manifest = JSONParser.parseObject(text(zf, "manifest.json", 8 << 20));
        }
        String name = manifest.get("name") instanceof String s && !s.isBlank() ? s : file.getFileName().toString().replaceFirst("\\.zip$", "");
        String overrides = manifest.get("overrides") instanceof String s && !s.isBlank() ? s : "overrides";
        String minecraft = "";
        String loader = "";
        if (manifest.get("minecraft") instanceof Map<?, ?> mc) {
            minecraft = String.valueOf(mc.get("version"));
            if (mc.get("modLoaders") instanceof List<?> loaders && !loaders.isEmpty() && loaders.get(0) instanceof Map<?, ?> first) {
                String lid = String.valueOf(first.get("id"));
                loader = lid.contains("-") ? lid.substring(0, lid.indexOf('-')) : lid;
            }
        }
        requireUsable(name, loader);
        List<String> notes = new ArrayList<>();
        int listed = manifest.get("files") instanceof List<?> l ? l.size() : 0;
        Result r = extract(file, root, id, name, Kind.CURSEFORGE, loader, minecraft, List.of(overrides + "/"), notes);
        if (listed > 0) {
            notes.add(listed + " mods are only listed by CurseForge and were not downloaded, because that needs a CurseForge key. "
                    + "Add them from the mods menu or the mods folder.");
        }
        return new Result(r.id(), r.dir(), r.name(), r.kind(), r.files(), notes);
    }

    static void requireUsable(String name, String loader) throws IOException {
        if (!loader.isEmpty() && !USABLE.contains(loader)) {
            throw new IOException(name + " is made for " + loader + ", Vellum loads Fabric mods");
        }
    }

    static String text(ZipFile zf, String entry, int limit) throws IOException {
        ZipEntry e = zf.getEntry(entry);
        if (e == null) {
            throw new IOException(entry + " is missing");
        }
        try (InputStream in = zf.getInputStream(e)) {
            byte[] b = in.readNBytes(limit + 1);
            if (b.length > limit) {
                throw new IOException(entry + " is too large");
            }
            return new String(b, StandardCharsets.UTF_8);
        }
    }

    static Result extract(Path file, Path root, String id, String name, Kind kind, String loader, String minecraft, List<String> prefixes,
            List<String> notes) throws IOException {
        String use = id != null ? id : PackInstaller.idFor(name, vellum.auto.Manifest.sha256(file));
        if (!use.matches("[0-9a-f]{1,16}")) {
            throw new IllegalArgumentException("bad pack id " + use);
        }
        Mrpack.Limits limits = Mrpack.Limits.DEFAULT;
        Files.createDirectories(root);
        Path dir = root.resolve(use);
        Path staging = Files.createTempDirectory(root, ".staging-");
        try (ZipFile zf = new ZipFile(file.toFile())) {
            Map<String, ZipEntry> chosen = new LinkedHashMap<>();
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) {
                    continue;
                }
                String rel = null;
                for (String p : prefixes) {
                    if (e.getName().startsWith(p)) {
                        rel = e.getName().substring(p.length());
                        break;
                    }
                }
                if (rel == null || rel.indexOf('/') < 0 || !Mrpack.TOP_FOLDERS.contains(rel.substring(0, rel.indexOf('/')))) {
                    continue;
                }
                Mrpack.checkPath(rel);
                if (chosen.size() >= limits.maxOverrideEntries()) {
                    throw new IOException("the pack has too many files");
                }
                chosen.put(rel, e);
            }
            long written = 0;
            Path base = staging.toAbsolutePath().normalize();
            for (var c : chosen.entrySet()) {
                Path target = base.resolve(c.getKey()).normalize();
                if (!target.startsWith(base)) {
                    throw new IOException("unsafe path: " + c.getKey());
                }
                Files.createDirectories(target.getParent());
                try (InputStream in = zf.getInputStream(c.getValue()); OutputStream out = Files.newOutputStream(target)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        written += n;
                        if (written > limits.maxOverrideBytes()) {
                            throw new IOException("the pack is larger than " + (limits.maxOverrideBytes() >> 20) + " MB");
                        }
                        out.write(buf, 0, n);
                    }
                }
            }
            clear(dir);
            Files.createDirectories(dir);
            Set<String> files = new LinkedHashSet<>(chosen.keySet());
            for (String rel : files) {
                Path to = dir.resolve(rel);
                Files.createDirectories(to.getParent());
                Files.move(staging.resolve(rel), to, StandardCopyOption.REPLACE_EXISTING);
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("name", name);
            meta.put("source", kind.name().toLowerCase());
            meta.put("loader", loader);
            meta.put("minecraft", minecraft);
            meta.put("files", new ArrayList<>(files));
            Packs.write(dir, meta);
            return new Result(use, dir, name, kind, files.size(), notes);
        } finally {
            PackInstaller.deleteTree(staging);
        }
    }

    /** Removes the files an earlier import of this pack put in its folder. */
    public static void clear(Path dir) {
        if (Packs.meta(dir).get("files") instanceof List<?> old) {
            for (Object o : old) {
                if (o instanceof String rel) {
                    try {
                        Mrpack.checkPath(rel);
                        Path p = dir.resolve(rel).normalize();
                        if (p.startsWith(dir.normalize())) {
                            Files.deleteIfExists(p);
                        }
                    } catch (IOException | IllegalArgumentException ignored) {
                    }
                }
            }
        }
    }
}
