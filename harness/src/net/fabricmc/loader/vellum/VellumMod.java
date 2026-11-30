package net.fabricmc.loader.vellum;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;

public final class VellumMod implements ModContainer {
    private final ModMetadataImpl metadata;
    private volatile Path jar;
    private final List<FileSystem> retired = new java.util.ArrayList<>();
    private final ModOrigin origin;
    private ClassLoader classLoader;
    private FileSystem zip;
    private List<Path> roots;
    private boolean closed;

    VellumMod(ModMetadataImpl metadata, Path jar, ClassLoader classLoader) {
        this.metadata = metadata;
        this.jar = jar;
        this.classLoader = classLoader;
        this.origin = new Origin(jar == null ? List.of() : List.of(jar), jar == null ? ModOrigin.Kind.UNKNOWN
                : ModOrigin.Kind.PATH);
    }

    private record Origin(List<Path> paths, Kind kind) implements ModOrigin {
        @Override
        public Kind getKind() {
            return kind;
        }

        @Override
        public List<Path> getPaths() {
            return paths;
        }

        @Override
        public String getParentModId() {
            throw new UnsupportedOperationException("Not a nested mod");
        }

        @Override
        public String getParentSubLocation() {
            throw new UnsupportedOperationException("Not a nested mod");
        }
    }

    public ModMetadataImpl metadataImpl() {
        return metadata;
    }

    public ClassLoader classLoader() {
        return classLoader;
    }

    public Path jarPath() {
        return jar;
    }

    public synchronized void repoint(Path newJar) {
        if (zip != null) {
            retired.add(zip);
            zip = null;
        }
        roots = null;
        jar = newJar;
    }

    public boolean isVirtual() {
        return jar == null;
    }

    @Override
    public ModMetadata getMetadata() {
        return metadata;
    }

    @Override
    public synchronized List<Path> getRootPaths() {
        if (roots == null) {
            if (closed || jar == null) {
                roots = List.of();
            } else if (Files.isDirectory(jar)) {
                roots = List.of(jar);
            } else {
                try {
                    zip = FileSystems.newFileSystem(jar, Map.of("accessMode", "readOnly"));
                } catch (IOException e) {
                    throw new UncheckedIOException("Could not open " + jar, e);
                }
                roots = List.of(zip.getRootDirectories().iterator().next());
            }
        }
        return roots;
    }

    @Override
    public ModOrigin getOrigin() {
        return origin;
    }

    @Override
    public Optional<ModContainer> getContainingMod() {
        return Optional.empty();
    }

    @Override
    public Collection<ModContainer> getContainedMods() {
        return List.of();
    }

    @Override
    public Path getRootPath() {
        List<Path> paths = getRootPaths();
        if (paths.isEmpty()) {
            throw new UnsupportedOperationException("Mod " + metadata.getId() + " has no root path");
        }
        return paths.get(0);
    }

    @Override
    public Path getPath(String file) {
        Optional<Path> found = findPath(file);
        if (found.isPresent()) {
            return found.get();
        }
        Path root = getRootPath();
        String name = file.startsWith("/") ? file.substring(1) : file;
        return root.resolve(name.replace("/", root.getFileSystem().getSeparator()));
    }

    synchronized void close() {
        closed = true;
        classLoader = null;
        roots = List.of();
        if (zip != null) {
            try {
                zip.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            zip = null;
        }
        for (FileSystem f : retired) {
            try {
                f.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        retired.clear();
    }

    @Override
    public String toString() {
        return metadata.toString();
    }
}
