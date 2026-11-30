package org.spongepowered.asm.mixin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
public @interface Interface {
    Class<?> iface();

    String prefix();

    boolean unique() default false;

    Remap remap() default Remap.ALL;

    enum Remap {
        ALL, FORCE, ONLY_PREFIXED, NONE
    }
}
