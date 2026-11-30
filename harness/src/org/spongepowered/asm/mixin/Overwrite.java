package org.spongepowered.asm.mixin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
public @interface Overwrite {
    String constraints() default "";

    boolean remap() default true;

    String[] aliases() default {};
}
