package vellum.status;

import java.nio.file.Path;
import net.minecraft.client.multiplayer.ServerData;
import vellum.auto.Brands;

public final class BrandSink {
    private BrandSink() {
    }

    static final Brands BRANDS = new Brands(Path.of(".vellum/brands.properties"));

    public static void seen(ServerData data, String brand) {
        if (data != null) {
            BRANDS.put(data.ip, brand);
        }
    }

    public static String of(ServerData data) {
        return BRANDS.get(data.ip);
    }
}
