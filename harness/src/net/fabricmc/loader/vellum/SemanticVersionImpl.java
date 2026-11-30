package net.fabricmc.loader.vellum;

import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;

public final class SemanticVersionImpl implements SemanticVersion {
    private static final Pattern DOT_SEPARATED_ID = Pattern.compile("[-0-9A-Za-z]+(\\.[-0-9A-Za-z]+)*");

    private final int[] components;
    private final String prerelease;
    private final String build;

    private SemanticVersionImpl(int[] components, String prerelease, String build) {
        this.components = components;
        this.prerelease = prerelease;
        this.build = build;
    }

    public static SemanticVersionImpl of(int... components) {
        return new SemanticVersionImpl(components.clone(), null, null);
    }

    public static SemanticVersionImpl parse(String version, boolean storeX) throws VersionParsingException {
        return parse(version, storeX, false);
    }

    public static SemanticVersionImpl parse(String version, boolean storeX, boolean emptyPrerelease)
            throws VersionParsingException {
        String rest = version;
        String build = null;
        String prerelease = null;
        int plus = rest.indexOf('+');
        if (plus >= 0) {
            build = rest.substring(plus + 1);
            rest = rest.substring(0, plus);
        }
        int dash = rest.indexOf('-');
        if (dash >= 0) {
            prerelease = rest.substring(dash + 1);
            rest = rest.substring(0, dash);
        }
        if (prerelease != null && (prerelease.isEmpty() ? !emptyPrerelease : !DOT_SEPARATED_ID.matcher(prerelease).matches())) {
            throw new VersionParsingException("Invalid prerelease string '" + prerelease + "'");
        }
        if (build != null && (build.isEmpty() || !DOT_SEPARATED_ID.matcher(build).matches())) {
            throw new VersionParsingException("Invalid build string '" + build + "'");
        }
        if (rest.endsWith(".") || rest.startsWith(".")) {
            throw new VersionParsingException("Malformed version number component list '" + rest + "'");
        }
        String[] parts = rest.split("\\.", -1);
        int[] components = new int[parts.length];
        boolean wildcard = false;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (storeX && (part.equals("x") || part.equals("X") || part.equals("*"))) {
                if (prerelease != null || build != null) {
                    throw new VersionParsingException("A wildcard version cannot have prerelease or build parts");
                }
                components[i] = COMPONENT_WILDCARD;
                wildcard = true;
                continue;
            }
            if (wildcard) {
                throw new VersionParsingException("Components after a wildcard must be wildcards");
            }
            if (part.isEmpty() || part.length() > 9) {
                throw new VersionParsingException("Could not parse version number component '" + part + "'");
            }
            int value = 0;
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c < '0' || c > '9') {
                    throw new VersionParsingException("Could not parse version number component '" + part + "'");
                }
                value = value * 10 + (c - '0');
            }
            components[i] = value;
        }
        if (components.length == 1 && components[0] == COMPONENT_WILDCARD) {
            throw new VersionParsingException("Versions of form 'x' are not supported");
        }
        return new SemanticVersionImpl(components, prerelease, build);
    }

    public static SemanticVersionImpl nextMinor(SemanticVersion v) {
        int[] c = significant(v);
        if (c.length >= 2) {
            return of(c[0], c[1] + 1);
        }
        return of(c[0] + 1);
    }

    public static SemanticVersionImpl nextMajor(SemanticVersion v) {
        return of(significant(v)[0] + 1);
    }

    public static SemanticVersionImpl lowerBound(SemanticVersion v) {
        int[] c = new int[v.getVersionComponentCount()];
        for (int i = 0; i < c.length; i++) {
            int value = v.getVersionComponent(i);
            c[i] = value == COMPONENT_WILDCARD ? 0 : value;
        }
        return new SemanticVersionImpl(c, v.getPrereleaseKey().orElse(null), v.getBuildKey().orElse(null));
    }

    public static SemanticVersionImpl upperBound(SemanticVersion v) {
        int[] c = significant(v);
        c[c.length - 1]++;
        return of(c);
    }

    private static int[] significant(SemanticVersion v) {
        int n = 0;
        while (n < v.getVersionComponentCount() && v.getVersionComponent(n) != COMPONENT_WILDCARD) {
            n++;
        }
        if (n == 0) {
            return new int[]{0};
        }
        int[] c = new int[n];
        for (int i = 0; i < n; i++) {
            c[i] = v.getVersionComponent(i);
        }
        return c;
    }

    @Override
    public int getVersionComponentCount() {
        return components.length;
    }

    @Override
    public int getVersionComponent(int pos) {
        if (pos < 0) {
            throw new IndexOutOfBoundsException(pos);
        }
        return pos < components.length ? components[pos] : 0;
    }

    @Override
    public Optional<String> getPrereleaseKey() {
        return Optional.ofNullable(prerelease);
    }

    @Override
    public Optional<String> getBuildKey() {
        return Optional.ofNullable(build);
    }

    @Override
    public boolean hasWildcard() {
        for (int c : components) {
            if (c == COMPONENT_WILDCARD) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String getFriendlyString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < components.length; i++) {
            if (i > 0) {
                sb.append('.');
            }
            if (components[i] == COMPONENT_WILDCARD) {
                sb.append('x');
            } else {
                sb.append(components[i]);
            }
        }
        if (prerelease != null) {
            sb.append('-').append(prerelease);
        }
        if (build != null) {
            sb.append('+').append(build);
        }
        return sb.toString();
    }

    @Override
    public int compareTo(Version other) {
        if (!(other instanceof SemanticVersion o)) {
            return getFriendlyString().compareTo(other.getFriendlyString());
        }
        int count = Math.max(components.length, o.getVersionComponentCount());
        for (int i = 0; i < count; i++) {
            int a = getVersionComponent(i);
            int b = o.getVersionComponent(i);
            if (a == COMPONENT_WILDCARD || b == COMPONENT_WILDCARD) {
                return 0;
            }
            if (a != b) {
                return Integer.compare(a, b);
            }
        }
        return comparePrerelease(prerelease, o.getPrereleaseKey().orElse(null));
    }

    private static int comparePrerelease(String a, String b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : 1) : -1;
        }
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            boolean xn = isNumeric(x[i]);
            boolean yn = isNumeric(y[i]);
            int c;
            if (xn && yn) {
                c = compareNumeric(x[i], y[i]);
            } else if (xn != yn) {
                c = xn ? -1 : 1;
            } else {
                c = x[i].compareTo(y[i]);
            }
            if (c != 0) {
                return c < 0 ? -1 : 1;
            }
        }
        return Integer.compare(x.length, y.length);
    }

    private static boolean isNumeric(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private static int compareNumeric(String a, String b) {
        String x = a.replaceFirst("^0+(?=.)", "");
        String y = b.replaceFirst("^0+(?=.)", "");
        if (x.length() != y.length()) {
            return Integer.compare(x.length(), y.length());
        }
        return x.compareTo(y);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SemanticVersionImpl s && compareTo((Version) s) == 0 && s.hasWildcard() == hasWildcard();
    }

    @Override
    public int hashCode() {
        int n = components.length;
        while (n > 1 && components[n - 1] == 0) {
            n--;
        }
        return Arrays.hashCode(Arrays.copyOf(components, n)) * 31 + (prerelease == null ? 0 : prerelease.hashCode());
    }

    @Override
    public String toString() {
        return getFriendlyString();
    }
}
