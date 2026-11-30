package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
public @interface Inject {
    String[] method() default {};

    Desc[] target() default {};

    Slice[] slice() default {};

    At[] at();

    boolean cancellable() default false;

    org.spongepowered.asm.mixin.injection.callback.LocalCapture locals() default org.spongepowered.asm.mixin.injection.callback.LocalCapture.NO_CAPTURE;

    boolean remap() default true;

    int require() default -1;

    int expect() default 1;

    int allow() default -1;

    String constraints() default "";

    String[] aliases() default {};

    String id() default "";
}
