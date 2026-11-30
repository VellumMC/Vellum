package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.version.VersionInterval;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public final class ModDependencyImpl implements ModDependency {
    private final Kind kind;
    private final String modId;
    private final List<VersionPredicate> predicates;
    private final List<VersionInterval> intervals;

    public ModDependencyImpl(Kind kind, String modId, Collection<String> requirements) throws VersionParsingException {
        this.kind = kind;
        this.modId = modId;
        List<VersionPredicate> parsed = new ArrayList<>();
        for (String r : requirements) {
            parsed.add(VersionPredicateImpl.parse(r));
        }
        if (parsed.isEmpty()) {
            parsed.add(VersionPredicateImpl.ANY);
        }
        this.predicates = List.copyOf(parsed);
        List<VersionInterval> merged = new ArrayList<>();
        for (VersionPredicate p : predicates) {
            if (p.getInterval() != null) {
                merged = VersionInterval.or(merged, p.getInterval());
            }
        }
        this.intervals = List.copyOf(merged);
    }

    @Override
    public Kind getKind() {
        return kind;
    }

    @Override
    public String getModId() {
        return modId;
    }

    @Override
    public boolean matches(Version version) {
        for (VersionPredicate p : predicates) {
            if (p.test(version)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Collection<VersionPredicate> getVersionRequirements() {
        return predicates;
    }

    @Override
    public List<VersionInterval> getVersionIntervals() {
        return intervals;
    }

    @Override
    public String toString() {
        return kind.getKey() + " " + modId + " " + predicates;
    }
}
