package org.spongepowered.asm.mixin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target({ElementType.FIELD, ElementType.METHOD})
public @interface Shadow {
    String prefix() default "";

    boolean remap() default true;

    String[] aliases() default {};
}
