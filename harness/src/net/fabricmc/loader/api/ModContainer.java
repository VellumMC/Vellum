package net.fabricmc.loader.api;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;

public interface ModContainer {
    ModMetadata getMetadata();

    List<Path> getRootPaths();

    default Optional<Path> findPath(String file) {
        String name = file.startsWith("/") ? file.substring(1) : file;
        for (Path root : getRootPaths()) {
            Path path = root.resolve(name.replace("/", root.getFileSystem().getSeparator())).normalize();
            if (path.startsWith(root) && Files.exists(path)) {
                return Optional.of(path);
            }
        }
        return Optional.empty();
    }

    ModOrigin getOrigin();

    Optional<ModContainer> getContainingMod();

    Collection<ModContainer> getContainedMods();

    @Deprecated
    default Path getRoot() {
        return getRootPath();
    }

    @Deprecated
    Path getRootPath();

    @Deprecated
    Path getPath(String file);
}
