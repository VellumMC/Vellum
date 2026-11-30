package net.fabricmc.loader.api.metadata.version;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.vellum.VersionPredicateImpl;

public interface VersionPredicate extends Predicate<Version> {
    Collection<? extends PredicateTerm> getTerms();

    VersionInterval getInterval();

    static VersionPredicate parse(String predicate) throws VersionParsingException {
        return VersionPredicateImpl.parse(predicate);
    }

    static Collection<VersionPredicate> parse(Collection<String> predicates) throws VersionParsingException {
        List<VersionPredicate> ret = new ArrayList<>(predicates.size());
        for (String predicate : predicates) {
            ret.add(parse(predicate));
        }
        return ret;
    }

    interface PredicateTerm {
        VersionComparisonOperator getOperator();

        Version getReferenceVersion();
    }
}
