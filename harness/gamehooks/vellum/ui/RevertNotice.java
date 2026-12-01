package vellum.ui;

import net.minecraft.client.Minecraft;
import vellum.auto.Revert;

/** Opens the screen that says a reload crashed and the game went back to the previous mods. */
public final class RevertNotice {
    private RevertNotice() {
    }

    public static void open() {
        String text = Revert.take();
        if (text == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.setScreenAndShow(new ProblemScreen(mc.gui.screen(), "The game would have crashed",
                "Vellum went back to the mods that worked.", text)));
    }
}
