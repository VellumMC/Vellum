package vellum.launch;

import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

final class Isolate {
    private Isolate() {
    }

    static void run(Class<?> anchor, String type, String method, Class<?>[] params, Object... args) throws Exception {
        Path jar = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Class.forName(type, true, loader).getMethod(method, params).invoke(null, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }
}
