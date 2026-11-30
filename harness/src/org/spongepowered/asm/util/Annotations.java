package org.spongepowered.asm.util;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.util.asm.AnnotationNodeHandle;
import org.spongepowered.asm.util.asm.IAnnotationHandle;

public final class Annotations {
    private static final String[] MERGEABLE = {"Overwrite", "Intrinsic", "Final", "Debug"};
    private static final String MIXIN_PACKAGE = "Lorg/spongepowered/asm/mixin/";

    private Annotations() {
    }

    public static IAnnotationHandle handleOf(Object annotation) {
        if (annotation instanceof IAnnotationHandle h) {
            return h;
        }
        if (annotation instanceof AnnotationNode n) {
            return new AnnotationNodeHandle(n);
        }
        if (annotation == null) {
            return new AnnotationNodeHandle(null);
        }
        throw new IllegalArgumentException("Could not create annotation handle for " + annotation.getClass().getName());
    }

    public static String getDesc(Class<? extends Annotation> annotationClass) {
        return Type.getDescriptor(annotationClass);
    }

    public static String getSimpleName(Class<? extends Annotation> annotationClass) {
        return annotationClass.getSimpleName();
    }

    public static String getSimpleName(AnnotationNode annotation) {
        String desc = annotation.desc;
        return desc.substring(desc.lastIndexOf('/') + 1, desc.length() - 1);
    }

    public static void setVisible(FieldNode field, Class<? extends Annotation> annotationClass, Object... value) {
        field.visibleAnnotations = add(field.visibleAnnotations, createNode(Type.getDescriptor(annotationClass), value));
    }

    public static void setInvisible(FieldNode field, Class<? extends Annotation> annotationClass, Object... value) {
        field.invisibleAnnotations = add(field.invisibleAnnotations, createNode(Type.getDescriptor(annotationClass), value));
    }

    public static void setVisible(MethodNode method, Class<? extends Annotation> annotationClass, Object... value) {
        method.visibleAnnotations = add(method.visibleAnnotations, createNode(Type.getDescriptor(annotationClass), value));
    }

    public static void setInvisible(MethodNode method, Class<? extends Annotation> annotationClass, Object... value) {
        method.invisibleAnnotations = add(method.invisibleAnnotations, createNode(Type.getDescriptor(annotationClass), value));
    }

    private static AnnotationNode createNode(String desc, Object... value) {
        AnnotationNode node = new AnnotationNode(desc);
        for (int pos = 0; pos < value.length - 1; pos += 2) {
            if (!(value[pos] instanceof String key)) {
                throw new IllegalArgumentException("Annotation keys must be strings, found " + value[pos].getClass().getSimpleName()
                        + " with " + value[pos] + " at index " + pos + " creating " + desc);
            }
            setValue(node, key, value[pos + 1]);
        }
        return node;
    }

    private static List<AnnotationNode> add(List<AnnotationNode> annotations, AnnotationNode annotation) {
        if (annotations == null) {
            annotations = new ArrayList<>(1);
        } else {
            annotations.removeIf(node -> node.desc.equals(annotation.desc));
        }
        annotations.add(annotation);
        return annotations;
    }

    public static AnnotationNode getVisible(FieldNode field, Class<? extends Annotation> annotationClass) {
        return get(field.visibleAnnotations, Type.getDescriptor(annotationClass));
    }

    public static AnnotationNode getInvisible(FieldNode field, Class<? extends Annotation> annotationClass) {
        return get(field.invisibleAnnotations, Type.getDescriptor(annotationClass));
    }

    public static AnnotationNode getVisible(MethodNode method, Class<? extends Annotation> annotationClass) {
        return get(method.visibleAnnotations, Type.getDescriptor(annotationClass));
    }

    public static AnnotationNode getInvisible(MethodNode method, Class<? extends Annotation> annotationClass) {
        return get(method.invisibleAnnotations, Type.getDescriptor(annotationClass));
    }

    @SafeVarargs
    public static AnnotationNode getSingleVisible(MethodNode method, Class<? extends Annotation>... annotationClasses) {
        return getSingle(method.visibleAnnotations, annotationClasses);
    }

    @SafeVarargs
    public static AnnotationNode getSingleInvisible(MethodNode method, Class<? extends Annotation>... annotationClasses) {
        return getSingle(method.invisibleAnnotations, annotationClasses);
    }

    public static AnnotationNode getVisible(ClassNode classNode, Class<? extends Annotation> annotationClass) {
        return get(classNode.visibleAnnotations, Type.getDescriptor(annotationClass));
    }

    public static AnnotationNode getInvisible(ClassNode classNode, Class<? extends Annotation> annotationClass) {
        return get(classNode.invisibleAnnotations, Type.getDescriptor(annotationClass));
    }

    public static AnnotationNode getVisibleParameter(MethodNode method, Class<? extends Annotation> annotationClass, int paramIndex) {
        return getParameter(method.visibleParameterAnnotations, Type.getDescriptor(annotationClass), paramIndex);
    }

    public static AnnotationNode getInvisibleParameter(MethodNode method, Class<? extends Annotation> annotationClass, int paramIndex) {
        return getParameter(method.invisibleParameterAnnotations, Type.getDescriptor(annotationClass), paramIndex);
    }

    public static AnnotationNode getParameter(List<AnnotationNode>[] parameterAnnotations, String annotationType, int paramIndex) {
        if (parameterAnnotations == null || paramIndex < 0 || paramIndex >= parameterAnnotations.length) {
            return null;
        }
        return get(parameterAnnotations[paramIndex], annotationType);
    }

    public static AnnotationNode get(List<AnnotationNode> annotations, String annotationType) {
        if (annotations == null) {
            return null;
        }
        for (AnnotationNode annotation : annotations) {
            if (annotationType.equals(annotation.desc)) {
                return annotation;
            }
        }
        return null;
    }

    private static AnnotationNode getSingle(List<AnnotationNode> annotations, Class<? extends Annotation>[] annotationClasses) {
        List<AnnotationNode> nodes = new ArrayList<>();
        for (Class<? extends Annotation> annotationClass : annotationClasses) {
            AnnotationNode annotation = get(annotations, Type.getDescriptor(annotationClass));
            if (annotation != null) {
                nodes.add(annotation);
            }
        }
        if (nodes.size() > 1) {
            StringBuilder names = new StringBuilder();
            for (AnnotationNode node : nodes) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append('@').append(getSimpleName(node));
            }
            throw new IllegalArgumentException("Conflicting annotations found: " + names);
        }
        return nodes.isEmpty() ? null : nodes.get(0);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getValue(AnnotationNode annotation) {
        return (T) getValue(annotation, "value");
    }

    public static <T> T getValue(AnnotationNode annotation, String key, T def) {
        T value = getValue(annotation, key);
        return value != null ? value : def;
    }

    @SuppressWarnings("unchecked")
    public static <T> T getValue(AnnotationNode annotation, String key, Class<?> annotationClass) {
        if (annotationClass == null) {
            throw new NullPointerException("annotationClass");
        }
        if (annotation == null) {
            return null;
        }
        Object value = getValue(annotation, key);
        if (value == null) {
            try {
                value = annotationClass.getDeclaredMethod(key).getDefaultValue();
            } catch (NoSuchMethodException ex) {
                return null;
            }
        }
        return (T) value;
    }

    @SuppressWarnings("unchecked")
    public static <T> T getValue(AnnotationNode annotation, String key) {
        if (annotation == null || annotation.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                return (T) annotation.values.get(i + 1);
            }
        }
        return null;
    }

    public static <T extends Enum<T>> T getValue(AnnotationNode annotation, String key, Class<T> enumClass, T def) {
        String[] value = getValue(annotation, key);
        if (value == null) {
            return def;
        }
        return toEnumValue(enumClass, value);
    }

    @SuppressWarnings("unchecked")
    public static <T> List<T> getValue(AnnotationNode annotation, String key, boolean notNull) {
        Object value = getValue(annotation, key);
        if (value instanceof List<?> list) {
            return (List<T>) list;
        }
        if (value != null) {
            List<T> list = new ArrayList<>();
            list.add((T) value);
            return list;
        }
        return Collections.emptyList();
    }

    public static <T extends Enum<T>> List<T> getValue(AnnotationNode annotation, String key, boolean notNull, Class<T> enumClass) {
        List<T> out = new ArrayList<>();
        Object value = getValue(annotation, key);
        if (value instanceof List<?> list) {
            for (Object element : list) {
                out.add(toEnumValue(enumClass, (String[]) element));
            }
        } else if (value instanceof String[] single) {
            out.add(toEnumValue(enumClass, single));
        }
        return out;
    }

    public static void setValue(AnnotationNode annotation, String key, Object value) {
        if (annotation.values == null) {
            annotation.values = new ArrayList<>();
        }
        for (int pos = 0; pos + 1 < annotation.values.size(); pos += 2) {
            if (key.equals(annotation.values.get(pos))) {
                annotation.values.set(pos + 1, packValue(value));
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(packValue(value));
    }

    private static Object packValue(Object value) {
        if (value instanceof Enum<?> e) {
            return new String[]{Type.getDescriptor(e.getDeclaringClass()), e.name()};
        }
        return value;
    }

    public static void merge(ClassNode from, ClassNode to) {
        to.visibleAnnotations = merge(from.visibleAnnotations, to.visibleAnnotations);
        to.invisibleAnnotations = merge(from.invisibleAnnotations, to.invisibleAnnotations);
    }

    public static void merge(MethodNode from, MethodNode to) {
        to.visibleAnnotations = merge(from.visibleAnnotations, to.visibleAnnotations);
        to.invisibleAnnotations = merge(from.invisibleAnnotations, to.invisibleAnnotations);
    }

    public static void merge(FieldNode from, FieldNode to) {
        to.visibleAnnotations = merge(from.visibleAnnotations, to.visibleAnnotations);
        to.invisibleAnnotations = merge(from.invisibleAnnotations, to.invisibleAnnotations);
    }

    private static List<AnnotationNode> merge(List<AnnotationNode> from, List<AnnotationNode> to) {
        if (from == null) {
            return to;
        }
        if (to == null) {
            to = new ArrayList<>();
        }
        for (AnnotationNode annotation : from) {
            if (!isMergeable(annotation)) {
                continue;
            }
            to.removeIf(node -> node.desc.equals(annotation.desc));
            to.add(annotation);
        }
        return to;
    }

    private static boolean isMergeable(AnnotationNode annotation) {
        if (!annotation.desc.startsWith(MIXIN_PACKAGE)) {
            return false;
        }
        String name = annotation.desc.substring(MIXIN_PACKAGE.length(), annotation.desc.length() - 1);
        for (String mergeable : MERGEABLE) {
            if (mergeable.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Enum<T>> T toEnumValue(Class<T> enumClass, String[] value) {
        if (!Type.getDescriptor(enumClass).equals(value[0])) {
            throw new IllegalArgumentException("The supplied enum class does not match the stored enum value");
        }
        return Enum.valueOf(enumClass, value[1]);
    }
}
