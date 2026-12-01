package vellum.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import vellum.auto.StatusInfo;
import vellum.auto.ServerLabel;
import vellum.status.BrandSink;
import vellum.status.StatusSink;

public final class VellumUi {
    private VellumUi() {
    }

    static final int ICON = 16;
    static final int GAP = 6;

    public static AbstractWidget titleWidget(Screen parent) {
        return new VellumFolder(parent);
    }

    // Drawn in the margin left of the row, right-aligned against the server icon, so rows keep their normal height.
    public static void entryLine(ServerSelectionList.OnlineServerEntry entry, GuiGraphicsExtractor g) {
        ServerData sd = entry.getServerData();
        if (sd.state() != ServerData.State.SUCCESSFUL && sd.state() != ServerData.State.INCOMPATIBLE) {
            return;
        }
        String version = sd.version == null ? "" : sd.version.getString();
        StatusInfo info = StatusSink.of(sd);
        badge(g, entry.getContentX() - GAP, entry.getContentY(), info, ServerLabel.of(version, BrandSink.of(sd)));
    }

    static void badge(GuiGraphicsExtractor g, int right, int y, StatusInfo info, ServerLabel server) {
        int room = right - 2;
        if (room < ICON) {
            return;
        }
        String loader = info != null ? info.loader() : server.loader();
        ServerLabel label = info != null ? new ServerLabel(loader, loader, server.version()) : server;
        IconStore.draw(g, IconStore.loader(loader), right - ICON, y, ICON);
        if (info != null && !info.pack().isEmpty()) {
            if (room >= ICON * 2 + 2) {
                IconStore.draw(g, IconStore.pack(info.packId().isEmpty() ? info.pack() : info.packId(), info.icon()), right - ICON * 2 - 2, y, ICON);
            }
            text(g, info.pack(), right, y + ICON + 1, room, 0xFFFFFFFF);
            text(g, label.text(), right, y + ICON + 10, room, 0xFFA0A0A0);
            return;
        }
        if (label.version().isEmpty() || Minecraft.getInstance().font.width(label.text()) <= room) {
            text(g, label.text(), right, y + ICON + 4, room, 0xFFA0A0A0);
            return;
        }
        text(g, label.name(), right, y + ICON + 1, room, 0xFFA0A0A0);
        text(g, label.version(), right, y + ICON + 10, room, 0xFFA0A0A0);
    }

    static void text(GuiGraphicsExtractor g, String text, int right, int y, int room, int color) {
        Font font = Minecraft.getInstance().font;
        String shown = font.width(text) <= room ? text : font.plainSubstrByWidth(text, Math.max(0, room - font.width("..."))) + "...";
        g.text(font, shown, right - font.width(shown), y, color);
    }
}
