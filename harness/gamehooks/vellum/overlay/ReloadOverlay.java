package vellum.overlay;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import vellum.hooks.ReloadLayout;
import vellum.hooks.ReloadState;

public final class ReloadOverlay {
    private ReloadOverlay() {
    }

    public static GuiGraphicsExtractor current;

    public static void drawCurrent() {
        GuiGraphicsExtractor g = current;
        current = null;
        if (g != null && ReloadState.active) {
            draw(g);
        }
    }

    static float read(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getFloat(o);
        } catch (ReflectiveOperationException e) {
            return 0f;
        }
    }

    public static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        Overlay overlay = mc.gui.overlay();
        Screen screen = mc.gui.screen();
        String phase;
        float lo;
        float hi;
        float part = 0f;
        if (screen instanceof LevelLoadingScreen) {
            phase = "Joining world";
            lo = 0.85f;
            hi = 1.0f;
            part = read(screen, "smoothedProgress");
        } else if (overlay != null) {
            phase = "Reloading resources";
            lo = 0.5f;
            hi = 0.8f;
            if (overlay instanceof LoadingOverlay) {
                part = read(overlay, "currentProgress");
            }
        } else if (screen != null) {
            phase = ReloadState.rejoin.isEmpty() ? "Opening world" : ReloadState.rejoin;
            lo = 0.8f;
            hi = 0.85f;
        } else {
            phase = ReloadState.status;
            lo = 0f;
            hi = 0f;
            part = 0f;
        }
        if (ReloadState.overlayFrames++ == 0) {
            ReloadState.log("  reload overlay first frame: overlay=" + overlay + " screen=" + screen);
        }
        ReloadState.status = phase;
        float progress = ReloadState.shown(lo, hi, part);
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        int[] rects = ReloadLayout.rects(w, h, progress, phase);
        for (int i = 0; i < rects.length; i += 5) {
            g.fill(rects[i], rects[i + 1], rects[i] + rects[i + 2], rects[i + 1] + rects[i + 3], rects[i + 4]);
        }
    }
}
