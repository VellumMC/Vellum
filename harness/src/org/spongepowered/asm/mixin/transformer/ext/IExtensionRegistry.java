package org.spongepowered.asm.mixin.transformer.ext;

import java.util.List;

public interface IExtensionRegistry {
    List<IExtension> getExtensions();

    List<IExtension> getActiveExtensions();

    <T extends IExtension> T getExtension(Class<? extends IExtension> extensionClass);
}
