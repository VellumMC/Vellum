package org.spongepowered.asm.mixin.transformer.ext;

import org.objectweb.asm.tree.ClassNode;

public interface ITargetClassContext {
    ClassNode getClassNode();
}
