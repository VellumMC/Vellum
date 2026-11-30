package vellum.installer;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.vellum.JSONParser;

final class Js {
    private Js() {
    }

    static Map<String, Object> parseObject(String text, String where) {
        try {
            return JSONParser.parseObject(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(where + " is not valid JSON: " + e.getMessage());
        }
    }

    static String str(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if (v == null || v == JSONParser.NULL) {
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

    static long num(Map<String, Object> o, String key, long fallback, String where) {
        Object v = o.get(key);
        if (v == null || v == JSONParser.NULL) {
            return fallback;
        }
        if (v instanceof Long l) {
            return l;
        }
        if (v instanceof Integer i) {
            return i;
        }
        throw new IllegalArgumentException(where + ": \"" + key + "\" must be a whole number");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if ((v == null || v == JSONParser.NULL) && !required) {
            return Map.of();
        }
        if (!(v instanceof Map)) {
            throw new IllegalArgumentException(where + ": \"" + key + "\" must be an object");
        }
        return (Map<String, Object>) v;
    }

    @SuppressWarnings("unchecked")
    static List<Object> arr(Map<String, Object> o, String key, boolean required, String where) {
        Object v = o.get(key);
        if ((v == null || v == JSONParser.NULL) && !required) {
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

    static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0);
        return sb.append('\n').toString();
    }

    private static void indent(StringBuilder sb, int depth) {
        sb.append("  ".repeat(depth));
    }

    private static void write(StringBuilder sb, Object v, int depth) {
        if (v == null || v == JSONParser.NULL) {
            sb.append("null");
        } else if (v instanceof String s) {
            quote(sb, s);
        } else if (v instanceof Boolean b) {
            sb.append(b);
        } else if (v instanceof BigDecimal d) {
            sb.append(d.toString());
        } else if (v instanceof Number n) {
            sb.append(n);
        } else if (v instanceof Map<?, ?> m) {
            if (m.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                indent(sb, depth + 1);
                quote(sb, String.valueOf(e.getKey()));
                sb.append(": ");
                write(sb, e.getValue(), depth + 1);
                sb.append(++i < m.size() ? ",\n" : "\n");
            }
            indent(sb, depth);
            sb.append('}');
        } else if (v instanceof List<?> l) {
            if (l.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append("[\n");
            for (int i = 0; i < l.size(); i++) {
                indent(sb, depth + 1);
                write(sb, l.get(i), depth + 1);
                sb.append(i + 1 < l.size() ? ",\n" : "\n");
            }
            indent(sb, depth);
            sb.append(']');
        } else {
            throw new IllegalArgumentException("cannot write " + v.getClass().getName());
        }
    }

    private static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
