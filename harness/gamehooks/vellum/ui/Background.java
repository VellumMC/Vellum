package vellum.ui;

/** Runs slow work, downloads and file reads, off the render thread. */
final class Background {
    private Background() {
    }

    static void run(String name, Runnable work) {
        Thread t = new Thread(work, name);
        t.setDaemon(true);
        t.setContextClassLoader(ClassLoader.getSystemClassLoader());
        t.start();
    }
}
