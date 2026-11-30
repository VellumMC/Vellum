package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
public @interface Group {
    String name() default "";

    int min() default -1;

    int max() default -1;
}
