package vellum.hooks;

public final class ReloadState {
    private ReloadState() {
    }

    public static volatile boolean active;
    public static volatile float progress;
    public static volatile String status = "";
    public static volatile String rejoin = "";
    public static volatile java.util.function.Consumer<String> logger;

    public static void log(String s) {
        java.util.function.Consumer<String> l = logger;
        if (l != null) {
            l.accept(s);
        }
    }

    static volatile float display;
    static volatile long lastSet = System.nanoTime();
    static volatile long lastFrame;

    public static void set(float p, String s) {
        if (p > progress) {
            lastSet = System.nanoTime();
        }
        progress = Math.max(progress, p);
        status = s;
    }

    public static void begin(String s) {
        progress = 0;
        display = 0;
        lastSet = System.nanoTime();
        lastFrame = 0;
        status = s;
        active = true;
    }

    public static float smooth() {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float creep = Math.min(0.06f, (now - lastSet) / 1e9f * 0.02f);
        float target = Math.min(0.99f, progress + creep);
        float d = display;
        d += (target - d) * Math.min(1f, dt * 4f);
        display = d;
        return d;
    }

    public static volatile int overlayFrames;

    public static void end() {
        if (active) {
            log("  reload ended: overlay frames=" + overlayFrames + " last status=" + status + " progress=" + Math.round(progress * 100) + "%");
        }
        overlayFrames = 0;
        rejoin = "";
        active = false;
    }

    public static float shown(float lo, float hi, float part) {
        float v = lo + (hi - lo) * Math.max(0, Math.min(1, part));
        set(v, status);
        return smooth();
    }
}
