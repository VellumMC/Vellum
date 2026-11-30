package vellum.autoinstall;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.fabricmc.loader.vellum.JSONParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.custom.CustomQueryAnswerPayload;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;
import net.minecraft.resources.Identifier;
import vellum.hooks.ReloadState;

public final class Payloads {
    private Payloads() {
    }

    public static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("vellum", "autoinstall");

    public record Offer(String json) implements CustomQueryPayload {
        @Override
        public Identifier id() {
            return CHANNEL;
        }

        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeBytes(json.getBytes(StandardCharsets.UTF_8));
        }
    }

    public record Answer(String json) implements CustomQueryAnswerPayload {
        @Override
        public void write(FriendlyByteBuf buf) {
            buf.writeBytes(json.getBytes(StandardCharsets.UTF_8));
        }
    }

    static String rest(FriendlyByteBuf buf) {
        byte[] b = new byte[Math.min(buf.readableBytes(), 65536)];
        buf.readBytes(b);
        buf.skipBytes(buf.readableBytes());
        return new String(b, StandardCharsets.UTF_8);
    }

    static Object field(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void log(String s) {
        ReloadState.log("  autoinstall: " + s);
    }

    static Map<String, Object> parse(String json) {
        try {
            return JSONParser.parseObject(json);
        } catch (RuntimeException e) {
            log("parse failed " + e);
            return Map.of();
        }
    }
}
