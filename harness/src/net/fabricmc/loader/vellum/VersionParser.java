package net.fabricmc.loader.vellum;

import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;

public final class VersionParser {
    private VersionParser() {
    }

    public static Version parse(String s, boolean storeX) throws VersionParsingException {
        if (s == null || s.isEmpty()) {
            throw new VersionParsingException("Version must be a non-empty string!");
        }
        try {
            return SemanticVersionImpl.parse(s, storeX);
        } catch (VersionParsingException e) {
            return new StringVersion(s);
        }
    }

    public static SemanticVersion parseSemantic(String s) throws VersionParsingException {
        if (s == null || s.isEmpty()) {
            throw new VersionParsingException("Version must be a non-empty string!");
        }
        return SemanticVersionImpl.parse(s, false);
    }
}
