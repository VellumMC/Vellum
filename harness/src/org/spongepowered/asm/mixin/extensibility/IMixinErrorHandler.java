package org.spongepowered.asm.mixin.extensibility;

import org.spongepowered.asm.logging.Level;

public interface IMixinErrorHandler {
    enum ErrorAction {
        NONE(Level.INFO),
        WARN(Level.WARN),
        ERROR(Level.FATAL);

        public final Level logLevel;

        ErrorAction(Level logLevel) {
            this.logLevel = logLevel;
        }
    }

    ErrorAction onPrepareError(IMixinConfig config, Throwable th, IMixinInfo mixin, ErrorAction action);

    ErrorAction onApplyError(String targetClassName, Throwable th, IMixinInfo mixin, ErrorAction action);
}
