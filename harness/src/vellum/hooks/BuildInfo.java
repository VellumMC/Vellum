package vellum.hooks;

import java.io.InputStream;
import java.util.Properties;

public final class BuildInfo {
    private BuildInfo() {
    }

    public static final boolean DEV = !"release".equals(property("type", "dev"));
    public static final String VERSION = property("version", "dev");

    static String property(String key, String fallback) {
        try (InputStream in = BuildInfo.class.getResourceAsStream("/vellum-build.properties")) {
            if (in == null) {
                return fallback;
            }
            Properties p = new Properties();
            p.load(in);
            return p.getProperty(key, fallback).trim();
        } catch (Exception e) {
            return fallback;
        }
    }
}
