package org.spongepowered.asm.mixin.injection;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target({ElementType.ANNOTATION_TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
public @interface At {
    String id() default "";

    String value();

    Shift shift() default Shift.NONE;

    int by() default 0;

    String[] args() default {};

    String target() default "";

    int ordinal() default -1;

    int opcode() default -1;

    boolean remap() default true;

    Desc[] desc() default {};

    enum Shift {
        NONE, BEFORE, AFTER, BY
    }
}
