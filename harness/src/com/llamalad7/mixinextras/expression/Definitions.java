package com.llamalad7.mixinextras.expression;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Definitions {
    Definition[] value();
}
