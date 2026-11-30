package net.fabricmc.loader.api;

public class EntrypointException extends RuntimeException {
    private final String key;

    public EntrypointException(String key, Throwable cause) {
        super("Exception while loading entries for entrypoint '" + key + "'!", cause);
        this.key = key;
    }

    public EntrypointException(String key, String causeModId, Throwable cause) {
        super("Exception while loading entries for entrypoint '" + key + "' provided by '" + causeModId + "'", cause);
        this.key = key;
    }

    public EntrypointException(String s) {
        super(s);
        this.key = "";
    }

    public EntrypointException(Throwable t) {
        super(t);
        this.key = "";
    }

    public String getKey() {
        return key;
    }
}
