package vellum.autoinstall;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;
import net.minecraft.resources.Identifier;
import vellum.auto.AutoConfig;
import vellum.auto.Installer;
import vellum.auto.Manifest;
import vellum.auto.Packs;
import vellum.auto.ReloadRequest;
import vellum.hooks.ReloadState;

public final class ClientBridge {
    private ClientBridge() {
    }

    public static final Path FILE = Path.of("config/vellum.properties");

    /** Read again on every use, so the settings screen takes effect at once. */
    static AutoConfig config() {
        return AutoConfig.load(FILE);
    }

    public static CustomQueryPayload readOffer(Identifier id, FriendlyByteBuf buf) {
        return Payloads.CHANNEL.equals(id) ? new Payloads.Offer(Payloads.rest(buf)) : null;
    }

    static String hostOf(String ip) {
        int i = ip.lastIndexOf(':');
        return i > 0 && ip.indexOf(':') == i ? ip.substring(0, i) : ip;
    }

    static int portOf(String ip) {
        int i = ip.lastIndexOf(':');
        try {
            return i > 0 && ip.indexOf(':') == i ? Integer.parseInt(ip.substring(i + 1)) : 25565;
        } catch (NumberFormatException e) {
            return 25565;
        }
    }

    public static boolean clientQuery(Object listener, Object packet) {
        try {
            ClientboundCustomQueryPacket pkt = (ClientboundCustomQueryPacket) packet;
            if (!(pkt.payload() instanceof Payloads.Offer offer)) {
                return false;
            }
            Map<String, Object> o = Payloads.parse(offer.json());
            Minecraft mc = (Minecraft) Payloads.field(listener, "minecraft");
            ServerData sd = (ServerData) Payloads.field(listener, "serverData");
            String manifest = String.valueOf(o.get("manifest"));
            int port = o.get("port") instanceof Number n ? n.intValue() : 0;
            String host = hostOf(sd.ip);
            String packName = o.get("name") instanceof String s ? s : "";
            Path profile = Packs.dir(manifest);
            boolean installed = Installer.installedManifest(profile).equals(manifest);
            String status = !config().clientEnabled() ? "disabled" : installed ? (Packs.isActive(manifest) ? "ok" : "switch") : "needed";
            ((Connection) Payloads.field(listener, "connection")).send(new ServerboundCustomQueryAnswerPacket(pkt.transactionId(),
                    new Payloads.Answer("{\"v\":1,\"status\":\"" + status + "\"}")));
            Payloads.log("server offered a modpack, answered " + status);
            String problem = status.equals("switch") ? ReloadRequest.check(profile) : null;
            if (problem != null) {
                Payloads.log("the modpack cannot be loaded: " + problem);
                ((Connection) Payloads.field(listener, "connection")).disconnect(Component.literal(problem));
            } else if (status.equals("switch")) {
                Packs.record(profile, packName, sd.ip);
                ReloadState.begin("Switching modpack");
                ReloadRequest.request(new ReloadRequest("multiplayer", sd.ip, sd.name, sd.type().name(), profile));
            } else if (status.equals("needed")) {
                start(mc, sd, host, port, manifest, profile, packName);
            }
            return true;
        } catch (Throwable t) {
            Payloads.log("query failed: " + t);
            return false;
        }
    }

    static void start(Minecraft mc, ServerData sd, String host, int port, String manifest, Path profile, String packName) {
        String ip = sd.ip;
        String name = sd.name;
        String type = sd.type().name();
        Thread t = new Thread(() -> {
            try {
                Manifest m = Installer.fetchManifest(host, port, manifest, config());
                Installer.Plan plan = Installer.plan(m, profile);
                if (config().clientConsent().equals("never")) {
                    Payloads.log("not installing, consent is set to never");
                    return;
                }
                if (config().clientConsent().equals("ask") && !ask(mc, host, plan)) {
                    Payloads.log("the player declined");
                    return;
                }
                ReloadState.begin("Installing server mods");
                Installer.Result r = Installer.install(host, port, plan, profile, msg -> ReloadState.set(0.3f, msg));
                Packs.record(profile, packName.isEmpty() ? m.name() : packName, ip);
                Payloads.log("installed " + r.downloaded() + " mods, removed " + r.removed() + ", " + r.bytes() + " bytes");
                String problem = ReloadRequest.check(profile);
                if (problem != null) {
                    Payloads.log("the modpack cannot be loaded: " + problem);
                    ReloadState.end();
                    mc.execute(() -> mc.setScreenAndShow(new vellum.ui.ProblemScreen(new TitleScreen(), problem)));
                    return;
                }
                ReloadRequest.request(new ReloadRequest("multiplayer", ip, name, type, profile));
            } catch (Throwable e) {
                Payloads.log("install failed: " + e);
                ReloadState.end();
            }
        }, "vellum-autoinstall");
        t.setDaemon(true);
        t.setContextClassLoader(ClassLoader.getSystemClassLoader());
        t.start();
    }

    static boolean ask(Minecraft mc, String host, Installer.Plan plan) throws Exception {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        boolean pack = plan.download().stream().anyMatch(e -> Manifest.isPack(e.name()));
        String text = (pack ? "A modpack file (" : plan.download().size() + " mods (") + (plan.bytes() >> 10) + " KB) will be downloaded from " + host
                + " into a pack folder shared by servers that host the same pack. Your own mods folder is not touched.\n\n"
                + "Mods run with full access to your computer. Only continue if you trust whoever runs this server"
                + (pack ? "; files that are not on Modrinth come straight from them." : ".");
        mc.execute(() -> mc.setScreenAndShow(new ConfirmScreen(answer::complete, Component.literal("Install mods from " + host + "?"),
                Component.literal(text), Component.literal("Install"), Component.literal("Cancel"))));
        boolean yes = answer.get(120, TimeUnit.SECONDS);
        mc.execute(() -> mc.setScreenAndShow(null));
        return yes;
    }
}
