package org.spongepowered.asm.util.asm;

import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public class MethodNodeEx extends MethodNode {
    private final String originalName;
    private final IMixinInfo owner;

    public MethodNodeEx(int access, String name, String desc, String signature, String[] exceptions, IMixinInfo owner) {
        super(ASM.API_VERSION, access, name, desc, signature, exceptions);
        this.originalName = name;
        this.owner = owner;
    }

    @Override
    public String toString() {
        return originalName + desc;
    }

    public String getQualifiedName() {
        return owner.getName() + "::" + name;
    }

    public String getOriginalName() {
        return originalName;
    }

    public IMixinInfo getOwner() {
        return owner;
    }

    public static String getName(MethodNode method) {
        return method instanceof MethodNodeEx ex ? ex.getOriginalName() : method.name;
    }
}
