package vellum.installer;

import java.util.List;

public record Pick(String version, String type, List<String> minecraft, JarSource client, JarSource server, boolean bundled,
        String releaseTime) {
    public Pick(String version, String type, List<String> minecraft, JarSource client, JarSource server, boolean bundled) {
        this(version, type, minecraft, client, server, bundled, "");
    }

    public boolean prerelease() {
        return !type.equals("release");
    }

    public String label() {
        return version + (bundled ? " (bundled)" : "") + (prerelease() ? " (prerelease)" : "");
    }

    public String defaultMinecraft() {
        return minecraft.get(0);
    }

    @Override
    public String toString() {
        return label();
    }
}
