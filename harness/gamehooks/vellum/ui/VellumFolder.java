package vellum.ui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.fabricmc.loader.api.FabricLoader;
import vellum.auto.ModList;
import vellum.auto.Packs;
import vellum.auto.ReloadRequest;
import vellum.auto.Slide;

/** The tab on the right edge of the title screen, which opens into a folder of Vellum's menus. */
public final class VellumFolder extends AbstractWidget {
    static final int BODY = 0xF21C1630;
    static final int EDGE = 0xFF967AFF;
    static final int ROW = 0xFF3A2E60;
    static final int ROW_HOVER = 0xFF6D4BE3;
    static final int GOLD = 0xFFF2B84B;
    static final int GREY = 0xFFAAA4BE;
    static final int TAB_W = 22;
    static final int TAB_H = 40;
    static final int PANEL_W = 108;
    static final int PANEL_H = 126;
    static final int HEAD_W = 52;
    static final int HEAD_H = 20;

    record Row(String label, String note, Runnable action) {
    }

    final Screen screen;
    final int top;
    final List<Row> rows = new ArrayList<>();
    final List<AbstractWidget> hidden = new ArrayList<>();
    final Slide slide = new Slide(180);
    boolean open;
    // The lit row stays lit after the mouse leaves it, until another one is pointed at.
    int chosen = -1;

    VellumFolder(Screen screen) {
        super(0, 0, TAB_W, TAB_H, Component.literal("Vellum"));
        this.screen = screen;
        this.top = screen.height / 4 + 40;
        Minecraft mc = Minecraft.getInstance();
        int mods = ModList.installed(FabricLoader.getInstance().getAllMods()).size();
        rows.add(new Row("Mods", String.valueOf(mods), () -> mc.setScreenAndShow(new ModsScreen(screen))));
        rows.add(new Row("Modpacks", String.valueOf(Packs.list().size()), () -> mc.setScreenAndShow(new PacksScreen(screen))));
        rows.add(new Row("Settings", "", () -> mc.setScreenAndShow(new SettingsScreen(screen))));
        if (Boolean.getBoolean("vellum.session")) {
            rows.add(new Row("Reload mods", "", () -> {
                String problem = ReloadRequest.check(null);
                if (problem == null) {
                    ReloadRequest.request(ReloadRequest.menu());
                } else {
                    mc.setScreenAndShow(new ProblemScreen(screen, problem));
                }
            }));
        }
        layout();
    }

    void layout() {
        if (open) {
            setRectangle(PANEL_W, HEAD_H + PANEL_H, screen.width - PANEL_W, top - HEAD_H);
        } else {
            setRectangle(TAB_W, TAB_H, screen.width - TAB_W, top + 10);
        }
    }

    // In a narrow window the folder covers menu buttons, which would otherwise still take the clicks.
    void toggle() {
        open = !open;
        chosen = open && Minecraft.getInstance().getLastInputType().isKeyboard() ? 0 : -1;
        slide.start(System.nanoTime());
        layout();
        for (AbstractWidget w : hidden) {
            w.visible = true;
        }
        hidden.clear();
        if (open) {
            for (GuiEventListener child : screen.children()) {
                if (child instanceof AbstractWidget w && w != this && w.visible && w.getRight() > getX() && w.getBottom() > top
                        && w.getY() < top + PANEL_H) {
                    w.visible = false;
                    hidden.add(w);
                }
            }
        }
    }

    int rowAt(double x, double y) {
        for (int i = 0; i < rows.size(); i++) {
            int ry = rowY(i);
            if (x >= getX() + 6 && x < screen.width - 6 && y >= ry && y < ry + 20) {
                return i;
            }
        }
        return -1;
    }

    int rowY(int i) {
        return top + 8 + i * 23;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubled) {
        if (!open) {
            toggle();
            return;
        }
        int row = rowAt(event.x(), event.y());
        if (row >= 0) {
            rows.get(row).action().run();
        } else if (event.y() < top) {
            toggle();
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!isFocused()) {
            return false;
        }
        if (event.isConfirmation() || event.isSelection()) {
            if (open && chosen >= 0) {
                rows.get(chosen).action().run();
            } else {
                toggle();
            }
        } else if (open && event.isEscape()) {
            toggle();
        } else if (open && (event.isUp() || event.isDown())) {
            int from = chosen < 0 && event.isUp() ? 0 : chosen;
            chosen = Math.floorMod(from + (event.isUp() ? -1 : 1), rows.size());
        } else {
            return false;
        }
        return true;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        double out = slide.step(open, System.nanoTime());
        IconStore.Icon logo = IconStore.logo();
        if (!open && out == 0) {
            shape(g, getX(), getY(), screen.width, getY() + TAB_H, isHovered() || isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard() ? 0xF22E2452 : BODY);
            IconStore.draw(g, logo, getX() + 3, getY() + 12, 16);
            return;
        }
        if (open) {
            int over = rowAt(mouseX, mouseY);
            if (over >= 0) {
                chosen = over;
            }
        }
        g.pose().pushMatrix();
        g.pose().translate((float) ((1 - out) * (PANEL_W - TAB_W)), 0);
        panel(g, screen.width - PANEL_W, logo);
        g.pose().popMatrix();
    }

    void panel(GuiGraphicsExtractor g, int x, IconStore.Icon logo) {
        Font font = Minecraft.getInstance().font;
        g.fill(x, top - HEAD_H + 2, x + HEAD_W, top, BODY);
        g.fill(x + 2, top - HEAD_H, x + HEAD_W - 2, top - HEAD_H + 2, BODY);
        g.fill(x, top, screen.width, top + PANEL_H, BODY);
        g.fill(x + 2, top - HEAD_H, x + HEAD_W - 2, top - HEAD_H + 1, EDGE);
        g.fill(x, top - HEAD_H + 2, x + 1, top + PANEL_H, EDGE);
        g.fill(x + 1, top - HEAD_H + 1, x + 2, top - HEAD_H + 2, EDGE);
        g.fill(x + HEAD_W - 2, top - HEAD_H + 1, x + HEAD_W - 1, top - HEAD_H + 2, EDGE);
        g.fill(x + HEAD_W - 1, top - HEAD_H + 2, x + HEAD_W, top, EDGE);
        g.fill(x + HEAD_W - 1, top, screen.width, top + 1, EDGE);
        g.fill(x, top + PANEL_H - 1, screen.width, top + PANEL_H, EDGE);
        IconStore.draw(g, logo, x + (HEAD_W - 16) / 2, top - HEAD_H + 3, 16);
        for (int i = 0; i < rows.size(); i++) {
            int ry = rowY(i);
            boolean lit = chosen == i;
            g.fill(x + 6, ry, screen.width - 6, ry + 20, 0xFF000000);
            g.fill(x + 7, ry + 1, screen.width - 7, ry + 19, lit ? ROW_HOVER : ROW);
            g.text(font, rows.get(i).label(), x + 12, ry + 6, 0xFFFFFFFF);
            String note = rows.get(i).note();
            g.text(font, note, screen.width - 12 - font.width(note), ry + 6, GOLD);
        }
        g.text(font, version(), x + 8, top + PANEL_H - 14, GREY);
    }

    static String version() {
        return vellum.hooks.BuildInfo.VERSION;
    }

    static void shape(GuiGraphicsExtractor g, int left, int y0, int right, int y1, int fill) {
        int cut = 6;
        for (int y = y0; y < y1; y++) {
            int inset = Math.max(0, Math.max(cut - (y - y0), cut - (y1 - 1 - y)));
            g.fill(left + inset, y, right, y + 1, fill);
            g.fill(left + inset, y, left + inset + 1, y + 1, EDGE);
        }
        g.fill(left + cut, y0, right, y0 + 1, EDGE);
        g.fill(left + cut, y1 - 1, right, y1, EDGE);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        out.add(NarratedElementType.TITLE, open && chosen >= 0 ? Component.literal("Vellum, " + rows.get(chosen).label()) : getMessage());
    }
}
