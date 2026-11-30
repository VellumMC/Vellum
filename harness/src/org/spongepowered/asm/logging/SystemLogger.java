package org.spongepowered.asm.logging;

import java.lang.System.Logger;

public final class SystemLogger implements ILogger {
    private final String id;
    private final Logger out;

    public SystemLogger(String id) {
        this.id = id;
        this.out = System.getLogger(id);
    }

    private static Logger.Level map(Level level) {
        return switch (level) {
            case FATAL, ERROR -> Logger.Level.ERROR;
            case WARN -> Logger.Level.WARNING;
            case INFO -> Logger.Level.INFO;
            case DEBUG -> Logger.Level.DEBUG;
            case TRACE -> Logger.Level.TRACE;
        };
    }

    private static String format(String message, Object[] params) {
        if (message == null || params == null || params.length == 0) {
            return message;
        }
        StringBuilder sb = new StringBuilder();
        int next = 0;
        int i = 0;
        while (i < message.length()) {
            if (message.startsWith("{}", i) && next < params.length) {
                sb.append(params[next++]);
                i += 2;
            } else {
                sb.append(message.charAt(i++));
            }
        }
        return sb.toString();
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public String getType() {
        return "System.Logger";
    }

    @Override
    public void catching(Level level, Throwable t) {
        out.log(map(level), "Catching " + t, t);
    }

    @Override
    public void catching(Throwable t) {
        catching(Level.ERROR, t);
    }

    @Override
    public void debug(String message, Object... params) {
        log(Level.DEBUG, message, params);
    }

    @Override
    public void debug(String message, Throwable t) {
        log(Level.DEBUG, message, t);
    }

    @Override
    public void error(String message, Object... params) {
        log(Level.ERROR, message, params);
    }

    @Override
    public void error(String message, Throwable t) {
        log(Level.ERROR, message, t);
    }

    @Override
    public void fatal(String message, Object... params) {
        log(Level.FATAL, message, params);
    }

    @Override
    public void fatal(String message, Throwable t) {
        log(Level.FATAL, message, t);
    }

    @Override
    public void info(String message, Object... params) {
        log(Level.INFO, message, params);
    }

    @Override
    public void info(String message, Throwable t) {
        log(Level.INFO, message, t);
    }

    @Override
    public void log(Level level, String message, Object... params) {
        Logger.Level mapped = map(level);
        if (out.isLoggable(mapped)) {
            Throwable last = params != null && params.length > 0 && params[params.length - 1] instanceof Throwable t ? t : null;
            out.log(mapped, format(message, params), last);
        }
    }

    @Override
    public void log(Level level, String message, Throwable t) {
        out.log(map(level), message, t);
    }

    @Override
    public <T extends Throwable> T throwing(T t) {
        out.log(Logger.Level.ERROR, "Throwing " + t, t);
        return t;
    }

    @Override
    public void trace(String message, Object... params) {
        log(Level.TRACE, message, params);
    }

    @Override
    public void trace(String message, Throwable t) {
        log(Level.TRACE, message, t);
    }

    @Override
    public void warn(String message, Object... params) {
        log(Level.WARN, message, params);
    }

    @Override
    public void warn(String message, Throwable t) {
        log(Level.WARN, message, t);
    }
}
