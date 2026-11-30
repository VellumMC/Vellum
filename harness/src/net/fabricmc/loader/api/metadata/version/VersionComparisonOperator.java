package net.fabricmc.loader.api.metadata.version;

import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.vellum.SemanticVersionImpl;

public enum VersionComparisonOperator {
    GREATER_EQUAL(">=", true, false) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) >= 0;
        }

        @Override
        public SemanticVersion minVersion(SemanticVersion version) {
            return version;
        }
    },
    LESS_EQUAL("<=", false, true) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) <= 0;
        }

        @Override
        public SemanticVersion maxVersion(SemanticVersion version) {
            return version;
        }
    },
    GREATER(">", false, false) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) > 0;
        }

        @Override
        public SemanticVersion minVersion(SemanticVersion version) {
            return version;
        }
    },
    LESS("<", false, false) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) < 0;
        }

        @Override
        public SemanticVersion maxVersion(SemanticVersion version) {
            return version;
        }
    },
    EQUAL("=", true, true) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) == 0;
        }

        @Override
        public SemanticVersion minVersion(SemanticVersion version) {
            return version;
        }

        @Override
        public SemanticVersion maxVersion(SemanticVersion version) {
            return version;
        }
    },
    SAME_TO_NEXT_MINOR("~", true, false) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) >= 0 && cmp(a, SemanticVersionImpl.nextMinor(b)) < 0;
        }

        @Override
        public SemanticVersion minVersion(SemanticVersion version) {
            return version;
        }

        @Override
        public SemanticVersion maxVersion(SemanticVersion version) {
            return SemanticVersionImpl.nextMinor(version);
        }
    },
    SAME_TO_NEXT_MAJOR("^", true, false) {
        @Override
        public boolean test(SemanticVersion a, SemanticVersion b) {
            return cmp(a, b) >= 0 && cmp(a, SemanticVersionImpl.nextMajor(b)) < 0;
        }

        @Override
        public SemanticVersion minVersion(SemanticVersion version) {
            return version;
        }

        @Override
        public SemanticVersion maxVersion(SemanticVersion version) {
            return SemanticVersionImpl.nextMajor(version);
        }
    };

    private final String serialized;
    private final boolean minInclusive;
    private final boolean maxInclusive;

    VersionComparisonOperator(String serialized, boolean minInclusive, boolean maxInclusive) {
        this.serialized = serialized;
        this.minInclusive = minInclusive;
        this.maxInclusive = maxInclusive;
    }

    private static int cmp(SemanticVersion a, SemanticVersion b) {
        return ((Version) a).compareTo(b);
    }

    public final String getSerialized() {
        return serialized;
    }

    public final boolean isMinInclusive() {
        return minInclusive;
    }

    public final boolean isMaxInclusive() {
        return maxInclusive;
    }

    public final boolean test(Version a, Version b) {
        if (a instanceof SemanticVersion sa && b instanceof SemanticVersion sb) {
            return test(sa, sb);
        }
        return switch (this) {
            case GREATER_EQUAL -> a.compareTo(b) >= 0;
            case LESS_EQUAL -> a.compareTo(b) <= 0;
            case GREATER -> a.compareTo(b) > 0;
            case LESS -> a.compareTo(b) < 0;
            default -> a.equals(b);
        };
    }

    public abstract boolean test(SemanticVersion a, SemanticVersion b);

    public SemanticVersion minVersion(SemanticVersion version) {
        return null;
    }

    public SemanticVersion maxVersion(SemanticVersion version) {
        return null;
    }
}
