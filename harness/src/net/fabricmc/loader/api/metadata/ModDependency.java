package net.fabricmc.loader.api.metadata;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionInterval;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public interface ModDependency {
    Kind getKind();

    String getModId();

    boolean matches(Version version);

    Collection<VersionPredicate> getVersionRequirements();

    List<VersionInterval> getVersionIntervals();

    enum Kind {
        DEPENDS("depends", true, false),
        RECOMMENDS("recommends", true, true),
        SUGGESTS("suggests", true, true),
        CONFLICTS("conflicts", false, true),
        BREAKS("breaks", false, false);

        private static final Map<String, Kind> map = createMap();

        private final String key;
        private final boolean positive;
        private final boolean soft;

        Kind(String key, boolean positive, boolean soft) {
            this.key = key;
            this.positive = positive;
            this.soft = soft;
        }

        public String getKey() {
            return key;
        }

        public boolean isPositive() {
            return positive;
        }

        public boolean isSoft() {
            return soft;
        }

        public static Kind parse(String key) {
            return map.get(key);
        }

        private static Map<String, Kind> createMap() {
            Map<String, Kind> ret = new HashMap<>();
            for (Kind kind : values()) {
                ret.put(kind.key, kind);
            }
            return ret;
        }
    }
}
