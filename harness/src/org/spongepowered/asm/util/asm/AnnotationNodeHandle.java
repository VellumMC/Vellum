package org.spongepowered.asm.util.asm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;

public final class AnnotationNodeHandle implements IAnnotationHandle {
    private final AnnotationNode node;

    public AnnotationNodeHandle(AnnotationNode node) {
        this.node = node;
    }

    public AnnotationNode getNode() {
        return node;
    }

    @Override
    public boolean exists() {
        return node != null;
    }

    @Override
    public String getDesc() {
        return node != null ? node.desc : null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getValue(String key) {
        if (node == null || node.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < node.values.size(); i += 2) {
            if (key.equals(node.values.get(i))) {
                return (T) node.values.get(i + 1);
            }
        }
        return null;
    }

    @Override
    public <T> T getValue(String key, T defaultValue) {
        T value = getValue(key);
        return value != null ? value : defaultValue;
    }

    @Override
    public <T> T getValue() {
        return getValue("value");
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        Object value = getValue(key);
        return value instanceof Boolean b ? b : defaultValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> List<T> getList(String key) {
        Object value = getValue(key);
        if (value instanceof List<?> list) {
            return (List<T>) list;
        }
        return value != null ? (List<T>) List.of(value) : Collections.emptyList();
    }

    @Override
    public <T> List<T> getList() {
        return getList("value");
    }

    @Override
    public IAnnotationHandle getAnnotation(String key) {
        Object value = getValue(key);
        if (value instanceof List<?> list && !list.isEmpty()) {
            value = list.get(0);
        }
        return new AnnotationNodeHandle(value instanceof AnnotationNode n ? n : null);
    }

    @Override
    public List<IAnnotationHandle> getAnnotationList(String key) {
        List<IAnnotationHandle> out = new ArrayList<>();
        for (Object value : this.<Object>getList(key)) {
            if (value instanceof AnnotationNode n) {
                out.add(new AnnotationNodeHandle(n));
            }
        }
        return out;
    }

    @Override
    public Type getTypeValue(String key) {
        Object value = getValue(key);
        if (value instanceof List<?> list && !list.isEmpty()) {
            value = list.get(0);
        }
        return value instanceof Type t ? t : null;
    }

    @Override
    public List<Type> getTypeList(String key) {
        List<Type> out = new ArrayList<>();
        for (Object value : this.<Object>getList(key)) {
            if (value instanceof Type t) {
                out.add(t);
            }
        }
        return out;
    }

    @Override
    public String toString() {
        return node == null ? "@<missing>" : "@" + node.desc;
    }
}
