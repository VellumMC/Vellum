package org.spongepowered.asm.mixin.transformer.ext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;

public final class Extensions implements IExtensionRegistry {
    private final List<IExtension> extensions = new ArrayList<>();
    private final Map<Class<? extends IExtension>, IExtension> extensionMap = new HashMap<>();
    private List<IExtension> activeExtensions = Collections.emptyList();

    public Extensions() {
    }

    public void add(IExtension extension) {
        extensions.add(extension);
        extensionMap.put(extension.getClass(), extension);
    }

    @Override
    public List<IExtension> getExtensions() {
        return Collections.unmodifiableList(extensions);
    }

    @Override
    public List<IExtension> getActiveExtensions() {
        return activeExtensions;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends IExtension> T getExtension(Class<? extends IExtension> extensionClass) {
        for (Map.Entry<Class<? extends IExtension>, IExtension> entry : extensionMap.entrySet()) {
            if (extensionClass.isAssignableFrom(entry.getKey())) {
                return (T) entry.getValue();
            }
        }
        throw new IllegalArgumentException("Extension for <" + extensionClass.getName() + "> is not registered");
    }

    public void select(MixinEnvironment environment) {
        List<IExtension> active = new ArrayList<>();
        for (IExtension extension : extensions) {
            if (extension.checkActive(environment)) {
                active.add(extension);
            }
        }
        activeExtensions = Collections.unmodifiableList(active);
    }

    public void preApply(ITargetClassContext context) {
        for (IExtension extension : activeExtensions) {
            extension.preApply(context);
        }
    }

    public void postApply(ITargetClassContext context) {
        for (IExtension extension : activeExtensions) {
            extension.postApply(context);
        }
    }

    public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
        for (IExtension extension : activeExtensions) {
            extension.export(env, name, force, classNode);
        }
    }
}
