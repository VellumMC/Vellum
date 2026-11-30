package net.fabricmc.loader.vellum;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.loader.api.metadata.ContactInformation;

public final class ContactInformationImpl implements ContactInformation {
    private final Map<String, String> map;

    public ContactInformationImpl(Map<String, String> map) {
        this.map = Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }

    @Override
    public Optional<String> get(String key) {
        return Optional.ofNullable(map.get(key));
    }

    @Override
    public Map<String, String> asMap() {
        return map;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ContactInformation c && c.asMap().equals(map);
    }

    @Override
    public int hashCode() {
        return map.hashCode();
    }

    @Override
    public String toString() {
        return map.toString();
    }
}
