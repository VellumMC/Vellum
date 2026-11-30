package org.spongepowered.asm.mixin.throwables;

public class MixinException extends RuntimeException {
    private static final long serialVersionUID = 2L;

    public MixinException(String message) {
        super(message);
    }

    public MixinException(Throwable cause) {
        super(cause);
    }

    public MixinException(String message, Throwable cause) {
        super(message, cause);
    }
}
