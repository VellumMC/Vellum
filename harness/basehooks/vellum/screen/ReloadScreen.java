package vellum.screen;

import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLRender;
import org.lwjgl.sdl.SDLSurface;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_FRect;
import vellum.hooks.ReloadLayout;
import vellum.hooks.ReloadState;

public final class ReloadScreen {
    private ReloadScreen() {
    }

    static Thread thread;
    static volatile boolean stop;
    static int option;
    static String dumpPath = System.getProperty("vellum.reload.dump");

    public static synchronized void start(long window) {
        ReloadState.log("  reload screen start window=0x" + Long.toHexString(window) + " running=" + (thread != null));
        if (thread != null || window == 0) {
            return;
        }
        stop = false;
        option = guiOption();
        Thread t = new Thread(() -> run(window), "vellum-reload-screen");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    public static synchronized void stop() {
        Thread t = thread;
        if (t == null) {
            return;
        }
        stop = true;
        try {
            t.join(3000);
        } catch (InterruptedException ignored) {
        }
        thread = null;
    }

    static void run(long window) {
        try {
            loop(window);
        } catch (Throwable t) {
            ReloadState.log("  reload screen failed: " + t);
        }
    }

    static void loop(long window) {
        long renderer = 0;
        SDLVideo.SDL_GL_MakeCurrent(window, 0);
        SDLVideo.SDL_GL_ResetAttributes();
        for (String driver : new String[]{"opengl", "opengles2"}) {
            renderer = SDLRender.SDL_CreateRenderer(window, driver);
            ReloadState.log("  reload screen renderer driver=" + driver + " handle=0x" + Long.toHexString(renderer)
                    + (renderer == 0 ? " error=" + org.lwjgl.sdl.SDLError.SDL_GetError() : ""));
            if (renderer != 0) {
                break;
            }
        }
        if (renderer == 0) {
            return;
        }
        SDL_FRect rect = SDL_FRect.calloc();
        IntBuffer w = BufferUtils.createIntBuffer(1);
        IntBuffer h = BufferUtils.createIntBuffer(1);
        int frames = 0;
        long started = System.nanoTime();
        try {
            while (!stop) {
                SDLEvents.SDL_PumpEvents();
                SDLRender.SDL_GetRenderOutputSize(renderer, w, h);
                draw(renderer, rect, w.get(0), h.get(0), ReloadState.smooth(), ReloadState.status, (System.nanoTime() - started) / 1e9);
                if (dumpPath != null && frames == 20) {
                    var surface = SDLRender.SDL_RenderReadPixels(renderer, null);
                    ReloadState.log("  reload screen frame dump " + (surface != null));
                    if (surface != null) {
                        SDLSurface.SDL_SaveBMP(surface, dumpPath);
                        SDLSurface.SDL_DestroySurface(surface);
                    }
                }
                SDLRender.SDL_RenderPresent(renderer);
                frames++;
                try {
                    Thread.sleep(25);
                } catch (InterruptedException e) {
                    break;
                }
            }
        } finally {
            ReloadState.log("  reload screen stopped after " + frames + " frames");
            SDLRender.SDL_DestroyRenderer(renderer);
            rect.free();
        }
    }

    static void fill(long r, SDL_FRect rect, float x, float y, float w, float h, int argb) {
        SDLRender.SDL_SetRenderDrawColor(r, (byte) (argb >> 16), (byte) (argb >> 8), (byte) argb, (byte) (argb >>> 24));
        rect.x(x).y(y).w(w).h(h);
        SDLRender.SDL_RenderFillRect(r, rect);
    }

    static int guiOption() {
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of("options.txt"))) {
                if (line.startsWith("guiScale:")) {
                    return Integer.parseInt(line.substring(9).trim());
                }
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    static void draw(long r, SDL_FRect rect, int width, int height, float progress, String status, double seconds) {
        fill(r, rect, 0, 0, width, height, ReloadLayout.BACKGROUND);
        int scale = ReloadLayout.guiScale(width, height, option);
        int[] rects = ReloadLayout.rects(width / scale, height / scale, progress, status);
        for (int i = 0; i < rects.length; i += 5) {
            fill(r, rect, rects[i] * scale, rects[i + 1] * scale, rects[i + 2] * scale, rects[i + 3] * scale, rects[i + 4]);
        }
    }
}
