package org.spongepowered.asm.service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class GlobalProperties implements IGlobalPropertyService {
    private record Key(String name) implements IPropertyKey {
        @Override
        public String toString() {
            return name;
        }
    }

    private final Map<String, Object> values = new ConcurrentHashMap<>();

    @Override
    public IPropertyKey resolveKey(String name) {
        return new Key(name);
    }

    private static String nameOf(IPropertyKey key) {
        if (key instanceof Key k) {
            return k.name();
        }
        throw new IllegalArgumentException("Property key was not created by this service: " + key);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getProperty(IPropertyKey key) {
        return (T) values.get(nameOf(key));
    }

    @Override
    public void setProperty(IPropertyKey key, Object value) {
        if (value == null) {
            values.remove(nameOf(key));
        } else {
            values.put(nameOf(key), value);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getProperty(IPropertyKey key, T defaultValue) {
        Object value = values.get(nameOf(key));
        return value != null ? (T) value : defaultValue;
    }

    @Override
    public String getPropertyString(IPropertyKey key, String defaultValue) {
        Object value = values.get(nameOf(key));
        return value != null ? value.toString() : defaultValue;
    }

    void clear() {
        values.clear();
    }
}
