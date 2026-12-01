package vellum.autoinstall;

import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import net.minecraft.network.protocol.login.custom.CustomQueryAnswerPayload;
import vellum.auto.AutoConfig;
import vellum.auto.FileServer;
import vellum.auto.Lifecycle;

public final class ServerBridge {
    private ServerBridge() {
    }

    static final AutoConfig CONFIG = AutoConfig.load(Path.of("config/vellum.properties"));
    static final AtomicInteger TX = new AtomicInteger(0x56454C4C);
    static final Map<Object, State> PENDING = new WeakHashMap<>();
    static final java.util.Set<Integer> ISSUED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static FileServer files;
    static boolean started;

    static final class State {
        final int tx;
        final long deadline = System.nanoTime() + 20_000_000_000L;
        boolean answered;

        State(int tx) {
            this.tx = tx;
        }
    }

    static synchronized void ensureServer() {
        if (started) {
            return;
        }
        started = true;
        if (!CONFIG.serverEnabled()) {
            return;
        }
        files = new FileServer(Path.of("vellum/modpack/mods"), Path.of("vellum/modpack"), CONFIG.serverName());
        try {
            int port = files.start(CONFIG.serverPort());
            Lifecycle.register(files);
            Payloads.log("serving " + files.manifest().entries().size() + " files on port " + port + (CONFIG.serverRequired() ? " (required)" : ""));
        } catch (java.io.IOException e) {
            Payloads.log("could not start the file server: " + e);
            files = null;
        }
    }

    public static boolean serverDefer(Object listener, Object profile) {
        try {
            ensureServer();
            if (files == null) {
                return false;
            }
            synchronized (PENDING) {
                State s = PENDING.get(listener);
                if (s == null) {
                    int tx = TX.getAndIncrement();
                    ISSUED.add(tx);
                    String json = "{\"v\":1,\"manifest\":\"" + files.manifest().hash() + "\",\"name\":" + vellum.auto.Manifest.quoted(files.manifest().name()) + ",\"port\":" + files.port() + ",\"required\":"
                            + CONFIG.serverRequired() + "}";
                    ((Connection) Payloads.field(listener, "connection")).send(new ClientboundCustomQueryPacket(tx, new Payloads.Offer(json)));
                    PENDING.put(listener, new State(tx));
                    return true;
                }
                if (s.answered) {
                    return false;
                }
                if (System.nanoTime() > s.deadline) {
                    s.answered = true;
                    if (CONFIG.serverRequired()) {
                        disconnect(listener, "This server requires Vellum auto-install, but your game did not answer.");
                        return true;
                    }
                    return false;
                }
                return true;
            }
        } catch (Throwable t) {
            Payloads.log("offer failed: " + t);
            return false;
        }
    }

    static final String[] FAKE_LOADERS = {"vanilla", "fabric", "quilt", "vellum", "forge", "neoforge", "purpur", "leaf", "paper", "sponge", "cuberite",
            "glowstone", "minestom", "sinytra-connector", "other"};
    static final String FAKE = vellum.hooks.BuildInfo.DEV ? System.getProperty("vellum.debug.fakeicon") : null;

    public static vellum.auto.StatusInfo localInfo() {
        vellum.auto.StatusInfo real = realInfo();
        if (FAKE == null) {
            return real;
        }
        String loader = FAKE.equals("cycle") ? FAKE_LOADERS[(int) (System.currentTimeMillis() / 1500 % FAKE_LOADERS.length)] : FAKE;
        return new vellum.auto.StatusInfo(loader, real.pack(), real.packId(), real.mods(), real.icon());
    }

    static vellum.auto.StatusInfo realInfo() {
        ensureServer();
        if (files == null) {
            return new vellum.auto.StatusInfo("vellum", "", "", 0, "");
        }
        try {
            vellum.auto.Manifest m = files.manifest();
            return new vellum.auto.StatusInfo("vellum", m.name(), vellum.auto.Packs.idOf(m.hash()), m.entries().size(), icon());
        } catch (java.io.IOException e) {
            return new vellum.auto.StatusInfo("vellum", "", "", 0, "");
        }
    }

    static String icon() {
        try {
            Path f = Path.of("vellum/modpack/icon.png");
            if (java.nio.file.Files.isRegularFile(f) && java.nio.file.Files.size(f) <= 15_000) {
                return java.util.Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(f));
            }
        } catch (java.io.IOException e) {
            return "";
        }
        return "";
    }

    static void disconnect(Object listener, String message) {
        ((net.minecraft.server.network.ServerLoginPacketListenerImpl) listener).disconnect(Component.literal(message));
    }

    public static CustomQueryAnswerPayload readAnswer(int tx, FriendlyByteBuf buf) {
        if (!ISSUED.contains(tx)) {
            return null;
        }
        if (!buf.getBoolean(buf.readerIndex())) {
            return null;
        }
        buf.readBoolean();
        return new Payloads.Answer(Payloads.rest(buf));
    }

    public static boolean serverAnswer(Object listener, Object packet) {
        try {
            ServerboundCustomQueryAnswerPacket pkt = (ServerboundCustomQueryAnswerPacket) packet;
            synchronized (PENDING) {
                State s = PENDING.get(listener);
                if (s == null || pkt.transactionId() != s.tx) {
                    return false;
                }
                s.answered = true;
                String status = pkt.payload() instanceof Payloads.Answer a ? String.valueOf(Payloads.parse(a.json()).get("status")) : "none";
                Payloads.log("client answered " + status + (pkt.payload() instanceof Payloads.Answer a2 ? " raw=" + a2.json() : " payload=" + pkt.payload()));
                if (!status.equals("ok") && CONFIG.serverRequired()) {
                    disconnect(listener, (status.equals("needed") || status.equals("switch"))
                            ? "This server provides mods through Vellum. They are being installed, and you will reconnect automatically."
                            : "This server requires Vellum auto-install. Enable it in your Vellum settings and try again.");
                }
                return true;
            }
        } catch (Throwable t) {
            Payloads.log("answer failed: " + t);
            return false;
        }
    }
}
