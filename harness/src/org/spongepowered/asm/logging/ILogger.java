package org.spongepowered.asm.logging;

public interface ILogger {
    String getId();

    String getType();

    void catching(Level level, Throwable t);

    void catching(Throwable t);

    void debug(String message, Object... params);

    void debug(String message, Throwable t);

    void error(String message, Object... params);

    void error(String message, Throwable t);

    void fatal(String message, Object... params);

    void fatal(String message, Throwable t);

    void info(String message, Object... params);

    void info(String message, Throwable t);

    void log(Level level, String message, Object... params);

    void log(Level level, String message, Throwable t);

    <T extends Throwable> T throwing(T t);

    void trace(String message, Object... params);

    void trace(String message, Throwable t);

    void warn(String message, Object... params);

    void warn(String message, Throwable t);
}
