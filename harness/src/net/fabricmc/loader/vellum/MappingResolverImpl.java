package net.fabricmc.loader.vellum;

import java.util.Collection;
import java.util.Set;
import net.fabricmc.loader.api.MappingResolver;

public final class MappingResolverImpl implements MappingResolver {
    public static final String NAMESPACE = "official";

    private static void check(String namespace) {
        if (!NAMESPACE.equals(namespace)) {
            throw new IllegalArgumentException("Unknown namespace '" + namespace + "', only " + NAMESPACE + " exists");
        }
    }

    @Override
    public Collection<String> getNamespaces() {
        return Set.of(NAMESPACE);
    }

    @Override
    public String getCurrentRuntimeNamespace() {
        return NAMESPACE;
    }

    @Override
    public String mapClassName(String namespace, String className) {
        check(namespace);
        return className;
    }

    @Override
    public String unmapClassName(String targetNamespace, String className) {
        check(targetNamespace);
        return className;
    }

    @Override
    public String mapFieldName(String namespace, String owner, String name, String descriptor) {
        check(namespace);
        return name;
    }

    @Override
    public String mapMethodName(String namespace, String owner, String name, String descriptor) {
        check(namespace);
        return name;
    }
}
