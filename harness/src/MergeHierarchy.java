import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class MergeHierarchy {
    enum Found {
        YES, NO, UNKNOWN
    }

    private final ClassLoader loader;
    private final Map<String, ClassModel> cache = new HashMap<>();
    private final Set<String> missing = new HashSet<>();

    MergeHierarchy(ClassLoader loader) {
        this.loader = loader;
    }

    ClassModel load(String internalName) {
        ClassModel cached = cache.get(internalName);
        if (cached != null) {
            return cached;
        }
        if (missing.contains(internalName)) {
            return null;
        }
        try (InputStream in = loader == null ? null : loader.getResourceAsStream(internalName + ".class")) {
            if (in != null) {
                ClassModel model = ClassFile.of().parse(in.readAllBytes());
                cache.put(internalName, model);
                return model;
            }
        } catch (Exception | LinkageError ignored) {
        }
        missing.add(internalName);
        return null;
    }

    Found field(ClassModel start, boolean includeStart, String name, String desc) {
        return walk(start, includeStart, m -> {
            for (FieldModel f : m.fields()) {
                if (f.fieldName().equalsString(name) && f.fieldType().equalsString(desc)) {
                    return true;
                }
            }
            return false;
        });
    }

    Found method(ClassModel start, boolean includeStart, String name, String desc) {
        return walk(start, includeStart, m -> {
            for (MethodModel f : m.methods()) {
                if (f.methodName().equalsString(name) && (desc == null || f.methodType().equalsString(desc))) {
                    return true;
                }
            }
            return false;
        });
    }

    Found methodNamed(String internalName, String name) {
        ClassModel model = load(internalName);
        if (model == null) {
            return Found.UNKNOWN;
        }
        return method(model, true, name, null);
    }

    private Found walk(ClassModel start, boolean includeStart, Predicate<ClassModel> hit) {
        ArrayDeque<ClassModel> queue = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        boolean unknown = false;
        if (includeStart) {
            queue.add(start);
        } else {
            unknown |= enqueue(start, queue, seen);
        }
        while (!queue.isEmpty()) {
            ClassModel m = queue.poll();
            if (hit.test(m)) {
                return Found.YES;
            }
            unknown |= enqueue(m, queue, seen);
        }
        return unknown ? Found.UNKNOWN : Found.NO;
    }

    private boolean enqueue(ClassModel m, ArrayDeque<ClassModel> queue, Set<String> seen) {
        boolean unknown = false;
        if (m.superclass().isPresent()) {
            unknown |= enqueueOne(m.superclass().get(), queue, seen);
        }
        for (ClassEntry i : m.interfaces()) {
            unknown |= enqueueOne(i, queue, seen);
        }
        return unknown;
    }

    private boolean enqueueOne(ClassEntry e, ArrayDeque<ClassModel> queue, Set<String> seen) {
        String name = e.asInternalName();
        if (!seen.add(name)) {
            return false;
        }
        ClassModel model = load(name);
        if (model == null) {
            return true;
        }
        queue.add(model);
        return false;
    }
}
