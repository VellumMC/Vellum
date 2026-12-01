package vellum.ui;

import com.mojang.blaze3d.Blaze3D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Lists why a set of mods was refused, while the game keeps running with the mods it already has. */
public final class ProblemScreen extends VellumScreen {
    static final int TOP = 48;
    static final int LINE = 10;

    final String problem;
    final String subtitle;
    final List<FormattedCharSequence> lines = new ArrayList<>();
    int scroll;

    public ProblemScreen(Screen parent, String problem) {
        this(parent, "These mods cannot be loaded", "The game is still running with the mods it had.", problem);
    }

    public ProblemScreen(Screen parent, String title, String subtitle, String problem) {
        super(title, parent);
        this.subtitle = subtitle;
        this.problem = problem;
    }

    @Override
    protected void init() {
        lines.clear();
        for (String line : problem.split("\n")) {
            lines.addAll(font.split(Component.literal(line), width - 40));
        }
        scroll = Math.min(scroll, most());
        addRenderableWidget(Button.builder(Component.literal("Open mods folder"), b -> openFolder())
                .bounds(width / 2 - 154, height - 28, 150, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 + 4, height - 28, 150, 20).build());
    }

    int visible() {
        return Math.max(1, (height - TOP - 36) / LINE);
    }

    int most() {
        return Math.max(0, lines.size() - visible());
    }

    @Override
    public boolean mouseScrolled(double x, double y, double across, double down) {
        scroll = Math.clamp(scroll - (int) Math.signum(down) * 3, 0, most());
        return true;
    }

    static void openFolder() {
        Path dir = Path.of(System.getProperty("vellum.mods", "mods"));
        try {
            Files.createDirectories(dir);
            Blaze3D.openPath(dir);
        } catch (Exception e) {
            System.err.println("  could not open " + dir + ": " + e);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, subtitle, width / 2, 30, 0xFFA0A0A0);
        for (int i = 0; i < visible() && scroll + i < lines.size(); i++) {
            g.text(font, lines.get(scroll + i), 20, TOP + i * LINE, 0xFFFFFFFF);
        }
    }
}
