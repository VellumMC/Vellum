package vellum.pack;

import java.util.List;
import java.util.Map;

final class Json {
    private Json() {
    }

    static String string(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if (v == null) {
            if (required) {
                throw new IllegalArgumentException(where + ": missing \"" + key + "\"");
            }
            return "";
        }
        if (!(v instanceof String s)) {
            throw new IllegalArgumentException(where + ": \"" + key + "\" must be a string");
        }
        if (required && s.isBlank()) {
            throw new IllegalArgumentException(where + ": \"" + key + "\" is empty");
        }
        return s;
    }

    static long number(Map<String, Object> o, String key, long fallback, String where) {
        Object v = o.get(key);
        if (v == null) {
            return fallback;
        }
        if (v instanceof Long l) {
            return l;
        }
        if (v instanceof Integer i) {
            return i;
        }
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && Math.abs(n.doubleValue()) < 9e15) {
            return n.longValue();
        }
        throw new IllegalArgumentException(where + ": \"" + key + "\" must be a whole number");
    }

    static boolean bool(Map<String, Object> o, String key, boolean fallback) {
        return o.get(key) instanceof Boolean b ? b : fallback;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if (v == null && !required) {
            return Map.of();
        }
        if (!(v instanceof Map)) {
            throw new IllegalArgumentException(where + ": \"" + key + "\" must be an object");
        }
        return (Map<String, Object>) v;
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if (v == null && !required) {
            return List.of();
        }
        if (!(v instanceof List)) {
            throw new IllegalArgumentException(where + ": \"" + key + "\" must be an array");
        }
        return (List<Object>) v;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> element(Object v, String where) {
        if (!(v instanceof Map)) {
            throw new IllegalArgumentException(where + ": expected an object");
        }
        return (Map<String, Object>) v;
    }

    static List<String> strings(Map<String, Object> o, String key, String where) {
        List<String> out = new java.util.ArrayList<>();
        for (Object v : array(o, key, false, where)) {
            if (v instanceof String s) {
                out.add(s);
            }
        }
        return out;
    }
}
