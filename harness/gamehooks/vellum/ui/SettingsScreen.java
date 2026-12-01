package vellum.ui;

import java.io.IOException;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vellum.auto.AutoConfig;
import vellum.autoinstall.ClientBridge;

/** Vellum's own options. They are kept in config/vellum.properties and take effect at once. */
public final class SettingsScreen extends VellumScreen {
    Button downloads;
    Button consent;
    Button reload;
    String error = "";

    public SettingsScreen(Screen parent) {
        super("Vellum settings", parent);
    }

    @Override
    boolean showTitle() {
        return false;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(new TabBar(parent, 3, width));
        int w = Math.min(260, width - 32);
        downloads = addRenderableWidget(Button.builder(Component.empty(), b -> {
            save("autoinstall.client.enabled", Boolean.toString(!config().clientEnabled()));
            refresh();
        }).bounds(width / 2 - w / 2, 76, w, 20).build());
        consent = addRenderableWidget(Button.builder(Component.empty(), b -> {
            save("autoinstall.client.consent", config().clientConsent().equals("ask") ? "always" : "ask");
            refresh();
        }).bounds(width / 2 - w / 2, 100, w, 20).build());
        reload = addRenderableWidget(Button.builder(Component.empty(), b -> {
            save("ui.ask-reload", Boolean.toString(!AutoConfig.flag(ClientBridge.FILE, "ui.ask-reload", true)));
            refresh();
        }).bounds(width / 2 - w / 2, 132, w, 20).build());
        refresh();
    }

    static AutoConfig config() {
        return AutoConfig.load(ClientBridge.FILE);
    }

    void save(String key, String value) {
        try {
            AutoConfig.set(ClientBridge.FILE, key, value);
            error = "";
        } catch (IOException e) {
            error = "Could not save: " + e.getMessage();
        }
    }

    void refresh() {
        AutoConfig c = config();
        downloads.setMessage(Component.literal("Download server modpacks: " + (c.clientEnabled() ? "On" : "Off")));
        consent.setMessage(Component.literal("Before installing: " + (c.clientConsent().equals("always") ? "Install automatically" : "Ask me")));
        consent.active = c.clientEnabled();
        reload.setMessage(Component.literal("After installing a mod: " + (AutoConfig.flag(ClientBridge.FILE, "ui.ask-reload", true) ? "Ask to reload" : "Never ask")));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, "Server modpacks", width / 2, 48, Style.WHITE);
        int room = Math.min(360, width - 32);
        g.textWithWordWrap(font, Component.literal("A server can offer mods or a modpack file when you join. They are kept in their own folder, "
                + "your mods folder is not touched. Mods run with full access to your computer, so only allow this for servers you trust."),
                width / 2 - room / 2, 160, room, Style.GREY);
        if (!error.isEmpty()) {
            g.centeredText(font, error, width / 2, 210, 0xFFFF6060);
        }
    }
}
