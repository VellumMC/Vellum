package org.spongepowered.asm.mixin.transformer.ext;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;

public interface IExtension {
    boolean checkActive(MixinEnvironment environment);

    void preApply(ITargetClassContext context);

    void postApply(ITargetClassContext context);

    void export(MixinEnvironment env, String name, boolean force, ClassNode classNode);
}
