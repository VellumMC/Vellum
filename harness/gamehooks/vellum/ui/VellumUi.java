package vellum.ui;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import vellum.auto.StatusInfo;
import vellum.status.StatusSink;

public final class VellumUi {
    private VellumUi() {
    }

    static final int ICON = 16;
    static final Pattern VERSION = Pattern.compile("\\d+(?:\\.\\d+)+(?:[-\\w.]*)?");
    static final String[] KNOWN = {"neoforge", "forge", "fabric", "quilt", "vellum", "purpur", "leaf", "paper", "spigot", "bukkit", "sponge", "cuberite",
            "glowstone", "minestom"};

    public static Button titleButton(Screen parent) {
        int w = 74;
        return Button.builder(Component.literal("Vellum"), b -> Minecraft.getInstance().setScreenAndShow(new VellumScreen(parent)))
                .bounds(parent.width - w - 4, parent.height - 36, w, 20).build();
    }

    static String[] guess(String versionName) {
        String v = versionName == null ? "" : versionName;
        String lower = v.toLowerCase(Locale.ROOT);
        String loader = "vanilla";
        for (String k : KNOWN) {
            if (lower.contains(k)) {
                loader = k;
                break;
            }
        }
        Matcher m = VERSION.matcher(v);
        return new String[]{loader, m.find() ? m.group() : v};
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
        String[] guess = guess(version);
        line(g, x, y, info, info != null ? info.loader() : guess[0], guess[1]);
    }

    static void line(GuiGraphicsExtractor g, int x, int y, StatusInfo info, String loader, String version) {
        Font font = Minecraft.getInstance().font;
        int ty = y + 4;
        if (info != null && !info.pack().isEmpty()) {
            IconStore.draw(g, IconStore.pack(info.packId().isEmpty() ? info.pack() : info.packId(), info.icon()), x, y, ICON);
            String label = info.pack() + " (" + info.mods() + (info.mods() == 1 ? " mod)" : " mods)");
            g.text(font, label, x + ICON + 4, ty, 0xFFFFFFFF);
            int lx = x + ICON + 4 + font.width(label) + 10;
            IconStore.draw(g, IconStore.loader(info.loader()), lx, y, ICON);
            g.text(font, info.loader() + " (" + version + ")", lx + ICON + 4, ty, 0xFFA0A0A0);
            return;
        }
        IconStore.draw(g, IconStore.loader(loader), x, y, ICON);
        g.text(font, loader + " (" + version + ")", x + ICON + 4, ty, 0xFFA0A0A0);
    }
}
