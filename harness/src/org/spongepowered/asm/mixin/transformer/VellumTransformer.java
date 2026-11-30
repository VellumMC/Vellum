package org.spongepowered.asm.mixin.transformer;

import java.util.Collections;
import java.util.List;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.IExtensionRegistry;

public final class VellumTransformer implements IMixinTransformer {
    public static final VellumTransformer INSTANCE = new VellumTransformer();

    private static final IExtensionRegistry NO_EXTENSIONS = new IExtensionRegistry() {
        @Override
        public List<IExtension> getExtensions() {
            return Collections.emptyList();
        }

        @Override
        public List<IExtension> getActiveExtensions() {
            return Collections.emptyList();
        }

        @Override
        public <T extends IExtension> T getExtension(Class<? extends IExtension> extensionClass) {
            throw new IllegalArgumentException("Extension for <" + extensionClass.getName() + "> is not registered");
        }
    };

    private VellumTransformer() {
    }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("Vellum weaves classes with its own weaver, this operation is not available");
    }

    @Override
    public void audit(MixinEnvironment environment) {
    }

    @Override
    public List<String> reload(String mixinClass, ClassNode classNode) {
        throw unsupported();
    }

    @Override
    public boolean computeFramesForClass(MixinEnvironment environment, String name, ClassNode classNode) {
        throw unsupported();
    }

    @Override
    public byte[] transformClassBytes(String name, String transformedName, byte[] basicClass) {
        throw unsupported();
    }

    @Override
    public byte[] transformClass(MixinEnvironment environment, String name, byte[] classBytes) {
        throw unsupported();
    }

    @Override
    public boolean transformClass(MixinEnvironment environment, String name, ClassNode classNode) {
        throw unsupported();
    }

    @Override
    public boolean couldTransformClass(MixinEnvironment environment, String name) {
        throw unsupported();
    }

    @Override
    public byte[] generateClass(MixinEnvironment environment, String name) {
        throw unsupported();
    }

    @Override
    public boolean generateClass(MixinEnvironment environment, String name, ClassNode classNode) {
        throw unsupported();
    }

    @Override
    public IExtensionRegistry getExtensions() {
        return NO_EXTENSIONS;
    }
}
