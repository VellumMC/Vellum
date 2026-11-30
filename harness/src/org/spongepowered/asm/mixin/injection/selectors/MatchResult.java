package org.spongepowered.asm.mixin.injection.selectors;

public enum MatchResult {
    NONE,
    WEAK,
    MATCH,
    EXACT_MATCH;

    public boolean isAtLeast(MatchResult other) {
        return other == null || other.ordinal() <= ordinal();
    }

    public boolean isMatch() {
        return ordinal() >= MATCH.ordinal();
    }

    public boolean isExactMatch() {
        return this == EXACT_MATCH;
    }
}
