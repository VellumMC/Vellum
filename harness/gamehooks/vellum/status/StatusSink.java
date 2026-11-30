package vellum.status;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.status.ServerStatus;
import vellum.auto.StatusInfo;

public final class StatusSink {
    private StatusSink() {
    }

    static final Map<ServerData, StatusInfo> BY_SERVER = Collections.synchronizedMap(new WeakHashMap<>());

    public static void seen(ServerData data, ServerStatus status) {
        StatusInfo info = StatusCodec.seen(status);
        if (info == null) {
            BY_SERVER.remove(data);
        } else {
            BY_SERVER.put(data, info);
        }
    }

    public static StatusInfo of(ServerData data) {
        return BY_SERVER.get(data);
    }
}
