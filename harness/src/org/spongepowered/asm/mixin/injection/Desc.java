package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target({ElementType.ANNOTATION_TYPE, ElementType.METHOD})
public @interface Desc {
    String id() default "";

    Class<?> owner() default void.class;

    String value();

    Class<?>[] args() default {};

    Class<?> ret() default void.class;

    int min() default 0;

    int max() default Integer.MAX_VALUE;
}
