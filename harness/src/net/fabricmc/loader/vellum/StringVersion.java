package net.fabricmc.loader.vellum;

import net.fabricmc.loader.api.Version;

public final class StringVersion implements Version {
    private final String value;

    public StringVersion(String value) {
        this.value = value;
    }

    @Override
    public String getFriendlyString() {
        return value;
    }

    @Override
    public int compareTo(Version o) {
        return value.compareTo(o.getFriendlyString());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StringVersion s && s.value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return value;
    }
}
