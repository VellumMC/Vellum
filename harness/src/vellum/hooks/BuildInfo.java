package vellum.hooks;

import java.io.InputStream;
import java.util.Properties;

public final class BuildInfo {
    private BuildInfo() {
    }

    public static final boolean DEV = !"release".equals(type());

    static String type() {
        try (InputStream in = BuildInfo.class.getResourceAsStream("/vellum-build.properties")) {
            if (in == null) {
                return "dev";
            }
            Properties p = new Properties();
            p.load(in);
            return p.getProperty("type", "dev").trim();
        } catch (Exception e) {
            return "dev";
        }
    }
}
