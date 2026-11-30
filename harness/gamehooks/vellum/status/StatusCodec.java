package vellum.status;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.protocol.status.ServerStatus;
import vellum.auto.StatusInfo;
import vellum.autoinstall.ServerBridge;

public final class StatusCodec {
    private StatusCodec() {
    }

    static final Map<ServerStatus, StatusInfo> SEEN = Collections.synchronizedMap(new WeakHashMap<>());

    public static StatusInfo seen(ServerStatus status) {
        return SEEN.get(status);
    }

    public static Codec<ServerStatus> wrap(Codec<ServerStatus> inner) {
        return new Codec<>() {
            @Override
            public <T> DataResult<Pair<ServerStatus, T>> decode(DynamicOps<T> ops, T input) {
                DataResult<Pair<ServerStatus, T>> r = inner.decode(ops, input);
                r.result().ifPresent(p -> ops.getMap(input).result().ifPresent(m -> {
                    T raw = m.get("vellum");
                    if (raw != null) {
                        ops.getStringValue(raw).result().map(StatusInfo::parse).ifPresent(info -> SEEN.put(p.getFirst(), info));
                    }
                }));
                return r;
            }

            @Override
            public <T> DataResult<T> encode(ServerStatus status, DynamicOps<T> ops, T prefix) {
                DataResult<T> r = inner.encode(status, ops, prefix);
                StatusInfo info;
                try {
                    info = ServerBridge.localInfo();
                } catch (Throwable t) {
                    return r;
                }
                return r.flatMap(t -> ops.mergeToMap(t, ops.createString("vellum"), ops.createString(info.json())));
            }
        };
    }
}
