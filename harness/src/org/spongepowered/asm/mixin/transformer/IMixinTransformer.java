package org.spongepowered.asm.mixin.transformer;

import java.util.List;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.ext.IExtensionRegistry;

public interface IMixinTransformer {
    void audit(MixinEnvironment environment);

    List<String> reload(String mixinClass, ClassNode classNode);

    boolean computeFramesForClass(MixinEnvironment environment, String name, ClassNode classNode);

    byte[] transformClassBytes(String name, String transformedName, byte[] basicClass);

    byte[] transformClass(MixinEnvironment environment, String name, byte[] classBytes);

    boolean transformClass(MixinEnvironment environment, String name, ClassNode classNode);

    boolean couldTransformClass(MixinEnvironment environment, String name);

    byte[] generateClass(MixinEnvironment environment, String name);

    boolean generateClass(MixinEnvironment environment, String name, ClassNode classNode);

    IExtensionRegistry getExtensions();
}
