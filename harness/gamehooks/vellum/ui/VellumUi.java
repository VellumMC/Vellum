package vellum.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import vellum.auto.StatusInfo;
import vellum.auto.ServerLabel;
import vellum.status.BrandSink;
import vellum.status.StatusSink;

public final class VellumUi {
    private VellumUi() {
    }

    static final int ICON = 16;

    public static Button titleButton(Screen parent) {
        int w = 74;
        return Button.builder(Component.literal("Vellum"), b -> Minecraft.getInstance().setScreenAndShow(new VellumScreen(parent)))
                .bounds(parent.width - w - 4, parent.height - 36, w, 20).build();
    }

    public static void entryLine(ServerSelectionList.OnlineServerEntry entry, GuiGraphicsExtractor g) {
        ServerData sd = entry.getServerData();
        int x = entry.getContentX() + 35;
        int y = entry.getContentY() + 33;
        if (sd.state() != ServerData.State.SUCCESSFUL && sd.state() != ServerData.State.INCOMPATIBLE) {
            return;
        }
        String version = sd.version == null ? "" : sd.version.getString();
        StatusInfo info = StatusSink.of(sd);
        line(g, x, y, info, ServerLabel.of(version, BrandSink.of(sd)));
    }

    static void line(GuiGraphicsExtractor g, int x, int y, StatusInfo info, ServerLabel server) {
        Font font = Minecraft.getInstance().font;
        int ty = y + 4;
        if (info != null && !info.pack().isEmpty()) {
            IconStore.draw(g, IconStore.pack(info.packId().isEmpty() ? info.pack() : info.packId(), info.icon()), x, y, ICON);
            String label = info.pack() + " (" + info.mods() + (info.mods() == 1 ? " mod)" : " mods)");
            g.text(font, label, x + ICON + 4, ty, 0xFFFFFFFF);
            int lx = x + ICON + 4 + font.width(label) + 10;
            IconStore.draw(g, IconStore.loader(info.loader()), lx, y, ICON);
            g.text(font, new ServerLabel(info.loader(), info.loader(), server.version()).text(), lx + ICON + 4, ty, 0xFFA0A0A0);
            return;
        }
        String loader = info != null ? info.loader() : server.loader();
        String text = info != null ? new ServerLabel(loader, loader, server.version()).text() : server.text();
        IconStore.draw(g, IconStore.loader(loader), x, y, ICON);
        g.text(font, text, x + ICON + 4, ty, 0xFFA0A0A0);
    }
}
