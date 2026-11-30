package org.spongepowered.asm.mixin.extensibility;

import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction;

public final class ErrorHandlers {
    private ErrorHandlers() {
    }

    public static ErrorAction onPrepareError(ClassLoader loader, IMixinConfig config, Throwable th, IMixinInfo mixin,
                                             ErrorAction action) {
        for (IMixinErrorHandler handler : instances(loader)) {
            ErrorAction result = handler.onPrepareError(config, th, mixin, action);
            if (result != null) {
                action = result;
            }
        }
        return action;
    }

    public static ErrorAction onApplyError(ClassLoader loader, String targetClassName, Throwable th, IMixinInfo mixin,
                                           ErrorAction action) {
        for (IMixinErrorHandler handler : instances(loader)) {
            ErrorAction result = handler.onApplyError(targetClassName, th, mixin, action);
            if (result != null) {
                action = result;
            }
        }
        return action;
    }

    private static java.util.List<IMixinErrorHandler> instances(ClassLoader loader) {
        java.util.List<IMixinErrorHandler> out = new java.util.ArrayList<>();
        for (String name : Mixins.getErrorHandlerClasses()) {
            try {
                Class<?> type = Class.forName(name, true, loader);
                out.add((IMixinErrorHandler) type.getDeclaredConstructor().newInstance());
            } catch (ReflectiveOperationException | LinkageError | ClassCastException ex) {
                System.getLogger("mixin").log(System.Logger.Level.WARNING, "Error handler " + name + " could not be created: " + ex);
            }
        }
        return out;
    }
}
