package com.llamalad7.mixinextras.sugar;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.PARAMETER)
public @interface Local {
    int ordinal() default -1;

    int index() default -1;

    String name() default "";

    boolean argsOnly() default false;
}
