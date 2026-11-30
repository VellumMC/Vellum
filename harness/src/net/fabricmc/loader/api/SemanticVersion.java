package net.fabricmc.loader.api;

import java.util.Optional;
import net.fabricmc.loader.vellum.VersionParser;

public interface SemanticVersion extends Version {
    int COMPONENT_WILDCARD = Integer.MIN_VALUE;

    int getVersionComponentCount();

    int getVersionComponent(int pos);

    Optional<String> getPrereleaseKey();

    Optional<String> getBuildKey();

    boolean hasWildcard();

    default int compareTo(SemanticVersion o) {
        return compareTo((Version) o);
    }

    static SemanticVersion parse(String s) throws VersionParsingException {
        return VersionParser.parseSemantic(s);
    }
}
