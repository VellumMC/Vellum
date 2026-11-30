package net.fabricmc.loader.vellum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.metadata.CustomValue;

public abstract class CustomValueImpl implements CustomValue {
    @SuppressWarnings("unchecked")
    public static CustomValue of(Object json) {
        if (json instanceof Map<?, ?> m) {
            Map<String, CustomValue> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m).entrySet()) {
                out.put(e.getKey(), of(e.getValue()));
            }
            return new ObjectValue(Collections.unmodifiableMap(out));
        }
        if (json instanceof List<?> l) {
            List<CustomValue> out = new ArrayList<>();
            for (Object o : l) {
                out.add(of(o));
            }
            return new ArrayValue(Collections.unmodifiableList(out));
        }
        if (json instanceof String s) {
            return new StringValue(s);
        }
        if (json instanceof Number n) {
            return new NumberValue(n);
        }
        if (json instanceof Boolean b) {
            return new BooleanValue(b);
        }
        return NullValue.INSTANCE;
    }

    @Override
    public CvObject getAsObject() {
        throw new ClassCastException("Not an object");
    }

    @Override
    public CvArray getAsArray() {
        throw new ClassCastException("Not an array");
    }

    @Override
    public String getAsString() {
        throw new ClassCastException("Not a string");
    }

    @Override
    public Number getAsNumber() {
        throw new ClassCastException("Not a number");
    }

    @Override
    public boolean getAsBoolean() {
        throw new ClassCastException("Not a boolean");
    }

    static final class ObjectValue extends CustomValueImpl implements CvObject {
        private final Map<String, CustomValue> map;

        ObjectValue(Map<String, CustomValue> map) {
            this.map = map;
        }

        @Override
        public CvType getType() {
            return CvType.OBJECT;
        }

        @Override
        public CvObject getAsObject() {
            return this;
        }

        @Override
        public int size() {
            return map.size();
        }

        @Override
        public boolean containsKey(String key) {
            return map.containsKey(key);
        }

        @Override
        public CustomValue get(String key) {
            return map.get(key);
        }

        @Override
        public Iterator<Map.Entry<String, CustomValue>> iterator() {
            return map.entrySet().iterator();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ObjectValue v && v.map.equals(map);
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

    static final class ArrayValue extends CustomValueImpl implements CvArray {
        private final List<CustomValue> list;

        ArrayValue(List<CustomValue> list) {
            this.list = list;
        }

        @Override
        public CvType getType() {
            return CvType.ARRAY;
        }

        @Override
        public CvArray getAsArray() {
            return this;
        }

        @Override
        public int size() {
            return list.size();
        }

        @Override
        public CustomValue get(int index) {
            return list.get(index);
        }

        @Override
        public Iterator<CustomValue> iterator() {
            return list.iterator();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ArrayValue v && v.list.equals(list);
        }

        @Override
        public int hashCode() {
            return list.hashCode();
        }

        @Override
        public String toString() {
            return list.toString();
        }
    }

    static final class StringValue extends CustomValueImpl {
        private final String value;

        StringValue(String value) {
            this.value = value;
        }

        @Override
        public CvType getType() {
            return CvType.STRING;
        }

        @Override
        public String getAsString() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof StringValue v && v.value.equals(value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }

        @Override
        public String toString() {
            return '"' + value + '"';
        }
    }

    static final class NumberValue extends CustomValueImpl {
        private final Number value;

        NumberValue(Number value) {
            this.value = value;
        }

        @Override
        public CvType getType() {
            return CvType.NUMBER;
        }

        @Override
        public Number getAsNumber() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof NumberValue v && v.value.equals(value);
        }

        @Override
        public int hashCode() {
            return value.hashCode();
        }

        @Override
        public String toString() {
            return value.toString();
        }
    }

    static final class BooleanValue extends CustomValueImpl {
        private final boolean value;

        BooleanValue(boolean value) {
            this.value = value;
        }

        @Override
        public CvType getType() {
            return CvType.BOOLEAN;
        }

        @Override
        public boolean getAsBoolean() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof BooleanValue v && v.value == value;
        }

        @Override
        public int hashCode() {
            return Boolean.hashCode(value);
        }

        @Override
        public String toString() {
            return Boolean.toString(value);
        }
    }

    static final class NullValue extends CustomValueImpl {
        static final NullValue INSTANCE = new NullValue();

        @Override
        public CvType getType() {
            return CvType.NULL;
        }

        @Override
        public String toString() {
            return "null";
        }
    }
}
