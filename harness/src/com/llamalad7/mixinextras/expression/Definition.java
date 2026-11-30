package com.llamalad7.mixinextras.expression;

import com.llamalad7.mixinextras.sugar.Local;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Target;

@Repeatable(Definitions.class)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Definition {
    String id();

    String[] method() default {};

    String[] field() default {};

    Class<?>[] type() default {};

    Local[] local() default {};
}
