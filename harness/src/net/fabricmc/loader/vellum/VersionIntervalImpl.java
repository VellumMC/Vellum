package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionInterval;

public final class VersionIntervalImpl implements VersionInterval {
    private final Version min;
    private final boolean minInclusive;
    private final Version max;
    private final boolean maxInclusive;

    public VersionIntervalImpl(Version min, boolean minInclusive, Version max, boolean maxInclusive) {
        this.min = min;
        this.minInclusive = min != null && minInclusive;
        this.max = max;
        this.maxInclusive = max != null && maxInclusive;
    }

    @Override
    public boolean isSemantic() {
        return (min == null || min instanceof SemanticVersion) && (max == null || max instanceof SemanticVersion);
    }

    @Override
    public Version getMin() {
        return min;
    }

    @Override
    public boolean isMinInclusive() {
        return minInclusive;
    }

    @Override
    public Version getMax() {
        return max;
    }

    @Override
    public boolean isMaxInclusive() {
        return maxInclusive;
    }

    private boolean unbounded() {
        return min == null && max == null;
    }

    public static VersionInterval and(VersionInterval a, VersionInterval b) {
        if (a == null || b == null) {
            return null;
        }
        if (!a.isSemantic() || !b.isSemantic()) {
            if (isUnbounded(a)) {
                return b;
            }
            if (isUnbounded(b) || sameBounds(a, b)) {
                return a;
            }
            return null;
        }
        Version min = a.getMin();
        boolean minInc = a.isMinInclusive();
        if (b.getMin() != null) {
            int c = min == null ? -1 : min.compareTo(b.getMin());
            if (c < 0) {
                min = b.getMin();
                minInc = b.isMinInclusive();
            } else if (c == 0) {
                minInc = minInc && b.isMinInclusive();
            }
        }
        Version max = a.getMax();
        boolean maxInc = a.isMaxInclusive();
        if (b.getMax() != null) {
            int c = max == null ? 1 : max.compareTo(b.getMax());
            if (c > 0) {
                max = b.getMax();
                maxInc = b.isMaxInclusive();
            } else if (c == 0) {
                maxInc = maxInc && b.isMaxInclusive();
            }
        }
        if (min != null && max != null) {
            int c = min.compareTo(max);
            if (c > 0 || (c == 0 && !(minInc && maxInc))) {
                return null;
            }
        }
        return new VersionIntervalImpl(min, minInc, max, maxInc);
    }

    private static boolean isUnbounded(VersionInterval i) {
        return i.getMin() == null && i.getMax() == null;
    }

    private static boolean sameBounds(VersionInterval a, VersionInterval b) {
        return Objects.equals(a.getMin(), b.getMin()) && Objects.equals(a.getMax(), b.getMax())
                && a.isMinInclusive() == b.isMinInclusive() && a.isMaxInclusive() == b.isMaxInclusive();
    }

    public static List<VersionInterval> and(Collection<VersionInterval> a, Collection<VersionInterval> b) {
        List<VersionInterval> out = new ArrayList<>();
        for (VersionInterval x : a) {
            for (VersionInterval y : b) {
                VersionInterval r = and(x, y);
                if (r != null) {
                    out.add(r);
                }
            }
        }
        return merge(out);
    }

    public static List<VersionInterval> or(Collection<VersionInterval> a, VersionInterval b) {
        List<VersionInterval> all = new ArrayList<>(a);
        if (b != null) {
            all.add(b);
        }
        return merge(all);
    }

    public static List<VersionInterval> not(VersionInterval interval) {
        if (!interval.isSemantic()) {
            throw new UnsupportedOperationException("Cannot invert a non semantic interval");
        }
        List<VersionInterval> out = new ArrayList<>();
        if (interval.getMin() != null) {
            out.add(new VersionIntervalImpl(null, false, interval.getMin(), !interval.isMinInclusive()));
        }
        if (interval.getMax() != null) {
            out.add(new VersionIntervalImpl(interval.getMax(), !interval.isMaxInclusive(), null, false));
        }
        return out;
    }

    public static List<VersionInterval> not(Collection<VersionInterval> intervals) {
        List<VersionInterval> result = new ArrayList<>(List.of(INFINITE));
        for (VersionInterval i : intervals) {
            result = and(result, not(i));
        }
        return result;
    }

    private static List<VersionInterval> merge(List<VersionInterval> list) {
        List<VersionInterval> semantic = new ArrayList<>();
        List<VersionInterval> other = new ArrayList<>();
        for (VersionInterval i : list) {
            if (i.isSemantic()) {
                semantic.add(i);
            } else if (!other.stream().anyMatch(o -> sameBounds(o, i))) {
                other.add(i);
            }
        }
        semantic.sort(Comparator.comparing(VersionInterval::getMin, (x, y) -> {
            if (x == null || y == null) {
                return x == y ? 0 : x == null ? -1 : 1;
            }
            return x.compareTo(y);
        }).thenComparing(i -> !i.isMinInclusive()));
        List<VersionInterval> out = new ArrayList<>();
        VersionInterval cur = null;
        for (VersionInterval next : semantic) {
            if (cur == null) {
                cur = next;
                continue;
            }
            if (touches(cur, next)) {
                Version max = cur.getMax();
                boolean maxInc = cur.isMaxInclusive();
                if (max != null) {
                    int c = next.getMax() == null ? -1 : max.compareTo(next.getMax());
                    if (c < 0) {
                        max = next.getMax();
                        maxInc = next.isMaxInclusive();
                    } else if (c == 0) {
                        maxInc = maxInc || next.isMaxInclusive();
                    }
                }
                cur = new VersionIntervalImpl(cur.getMin(), cur.isMinInclusive(), max, maxInc);
            } else {
                out.add(cur);
                cur = next;
            }
        }
        if (cur != null) {
            out.add(cur);
        }
        out.addAll(other);
        return out;
    }

    private static boolean touches(VersionInterval cur, VersionInterval next) {
        if (cur.getMax() == null || next.getMin() == null) {
            return true;
        }
        int c = cur.getMax().compareTo(next.getMin());
        return c > 0 || (c == 0 && (cur.isMaxInclusive() || next.isMinInclusive()));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof VersionInterval i && sameBounds(this, i);
    }

    @Override
    public int hashCode() {
        return Objects.hash(min, max, minInclusive, maxInclusive);
    }

    @Override
    public String toString() {
        if (unbounded()) {
            return "(-∞,∞)";
        }
        return (min == null ? "(-∞" : (minInclusive ? "[" : "(") + min) + ","
                + (max == null ? "∞)" : max + (maxInclusive ? "]" : ")"));
    }
}
