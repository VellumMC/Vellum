package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
public @interface ModifyConstant {
    String[] method() default {};

    Desc[] target() default {};

    Slice[] slice() default {};

    Constant[] constant() default {};

    boolean remap() default true;

    int require() default -1;

    int expect() default 1;

    int allow() default -1;

    String constraints() default "";

    String[] aliases() default {};

    String id() default "";
}
