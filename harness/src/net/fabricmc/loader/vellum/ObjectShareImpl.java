package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.fabricmc.loader.api.ObjectShare;

public final class ObjectShareImpl implements ObjectShare {
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, List<BiConsumer<String, Object>>> waiting = new HashMap<>();

    private static void validate(String key) {
        Objects.requireNonNull(key, "key");
        int pos = key.indexOf(':');
        if (pos <= 0 || pos == key.length() - 1) {
            throw new IllegalArgumentException("invalid key, must be modid:subkey");
        }
    }

    @Override
    public Object get(String key) {
        validate(key);
        synchronized (this) {
            return values.get(key);
        }
    }

    @Override
    public void whenAvailable(String key, BiConsumer<String, Object> consumer) {
        validate(key);
        Objects.requireNonNull(consumer, "consumer");
        Object value;
        synchronized (this) {
            value = values.get(key);
            if (value == null) {
                waiting.computeIfAbsent(key, k -> new ArrayList<>()).add(consumer);
                return;
            }
        }
        consumer.accept(key, value);
    }

    @Override
    public Object put(String key, Object value) {
        validate(key);
        Objects.requireNonNull(value, "value");
        Object old;
        List<BiConsumer<String, Object>> pending;
        synchronized (this) {
            old = values.put(key, value);
            pending = waiting.remove(key);
        }
        dispatch(key, value, pending);
        return old;
    }

    @Override
    public Object putIfAbsent(String key, Object value) {
        validate(key);
        Objects.requireNonNull(value, "value");
        Object old;
        List<BiConsumer<String, Object>> pending = null;
        synchronized (this) {
            old = values.putIfAbsent(key, value);
            if (old == null) {
                pending = waiting.remove(key);
            }
        }
        dispatch(key, value, pending);
        return old;
    }

    @Override
    public Object remove(String key) {
        validate(key);
        synchronized (this) {
            return values.remove(key);
        }
    }

    public synchronized void clear() {
        values.clear();
        waiting.clear();
    }

    private static void dispatch(String key, Object value, List<BiConsumer<String, Object>> pending) {
        if (pending != null) {
            for (BiConsumer<String, Object> c : pending) {
                c.accept(key, value);
            }
        }
    }
}
