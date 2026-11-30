package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionComparisonOperator;
import net.fabricmc.loader.api.metadata.version.VersionInterval;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public final class VersionPredicateImpl implements VersionPredicate {
    public static final VersionPredicateImpl ANY = new VersionPredicateImpl(List.of(), VersionInterval.INFINITE);

    private final List<Term> terms;
    private final VersionInterval interval;

    private VersionPredicateImpl(List<Term> terms, VersionInterval interval) {
        this.terms = terms;
        this.interval = interval;
    }

    public static final class Term implements PredicateTerm {
        private final VersionComparisonOperator operator;
        private final Version version;

        Term(VersionComparisonOperator operator, Version version) {
            this.operator = operator;
            this.version = version;
        }

        @Override
        public VersionComparisonOperator getOperator() {
            return operator;
        }

        @Override
        public Version getReferenceVersion() {
            return version;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Term t && t.operator == operator && t.version.equals(version);
        }

        @Override
        public int hashCode() {
            return Objects.hash(operator, version);
        }

        @Override
        public String toString() {
            return operator.getSerialized() + version;
        }
    }

    public static VersionPredicateImpl parse(String text) throws VersionParsingException {
        String s = text == null ? "" : text.trim();
        if (s.isEmpty() || s.equals("*")) {
            return ANY;
        }
        List<String> tokens = new ArrayList<>();
        for (String t : s.split("\\s+")) {
            if (!tokens.isEmpty() && isOperatorOnly(tokens.get(tokens.size() - 1))) {
                tokens.set(tokens.size() - 1, tokens.get(tokens.size() - 1) + t);
            } else {
                tokens.add(t);
            }
        }
        List<Term> terms = new ArrayList<>();
        VersionInterval interval = VersionInterval.INFINITE;
        for (String token : tokens) {
            Term term = parseTerm(token);
            terms.add(term);
            interval = VersionInterval.and(interval, intervalOf(term));
            if (interval == null) {
                break;
            }
        }
        return new VersionPredicateImpl(List.copyOf(terms), interval);
    }

    private static boolean isOperatorOnly(String t) {
        return t.equals(">=") || t.equals("<=") || t.equals(">") || t.equals("<") || t.equals("=") || t.equals("~")
                || t.equals("^");
    }

    private static Term parseTerm(String token) throws VersionParsingException {
        VersionComparisonOperator op = VersionComparisonOperator.EQUAL;
        int length = 0;
        for (VersionComparisonOperator candidate : VersionComparisonOperator.values()) {
            String ser = candidate.getSerialized();
            if (token.startsWith(ser) && ser.length() > length) {
                op = candidate;
                length = ser.length();
            }
        }
        String rest = token.substring(length);
        if (rest.isEmpty() || isOperatorChar(rest.charAt(0))) {
            throw new VersionParsingException("Missing version in predicate term '" + token + "'");
        }
        if (rest.endsWith("-")) {
            try {
                return new Term(op, SemanticVersionImpl.parse(rest, true, true));
            } catch (VersionParsingException ignored) {
            }
        }
        return new Term(op, VersionParser.parse(rest, true));
    }

    private static boolean isOperatorChar(char c) {
        return c == '>' || c == '<' || c == '=' || c == '~' || c == '^';
    }

    private static VersionInterval intervalOf(Term term) {
        VersionComparisonOperator op = term.operator;
        if (!(term.version instanceof SemanticVersion v)) {
            return switch (op) {
                case GREATER_EQUAL -> new VersionIntervalImpl(term.version, true, null, false);
                case GREATER -> new VersionIntervalImpl(term.version, false, null, false);
                case LESS_EQUAL -> new VersionIntervalImpl(null, false, term.version, true);
                case LESS -> new VersionIntervalImpl(null, false, term.version, false);
                default -> new VersionIntervalImpl(term.version, true, term.version, true);
            };
        }
        boolean wild = v.hasWildcard();
        SemanticVersion low = wild ? SemanticVersionImpl.lowerBound(v) : v;
        SemanticVersion up = wild ? SemanticVersionImpl.upperBound(v) : v;
        switch (op) {
            case GREATER_EQUAL:
                return new VersionIntervalImpl(low, true, null, false);
            case GREATER:
                return wild ? new VersionIntervalImpl(up, true, null, false)
                        : new VersionIntervalImpl(v, false, null, false);
            case LESS_EQUAL:
                return wild ? new VersionIntervalImpl(null, false, up, false)
                        : new VersionIntervalImpl(null, false, v, true);
            case LESS:
                return new VersionIntervalImpl(null, false, low, false);
            case EQUAL:
                return wild ? new VersionIntervalImpl(low, true, up, false) : new VersionIntervalImpl(v, true, v, true);
            case SAME_TO_NEXT_MINOR:
                return new VersionIntervalImpl(low, true, SemanticVersionImpl.nextMinor(v), false);
            default:
                return new VersionIntervalImpl(low, true, SemanticVersionImpl.nextMajor(v), false);
        }
    }

    @Override
    public boolean test(Version version) {
        for (Term t : terms) {
            if (!t.operator.test(version, t.version)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public List<Term> getTerms() {
        return terms;
    }

    @Override
    public VersionInterval getInterval() {
        return interval;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof VersionPredicateImpl p && p.terms.equals(terms);
    }

    @Override
    public int hashCode() {
        return terms.hashCode();
    }

    @Override
    public String toString() {
        if (terms.isEmpty()) {
            return "*";
        }
        StringBuilder sb = new StringBuilder();
        for (Term t : terms) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(t);
        }
        return sb.toString();
    }
}
