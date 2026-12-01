package vellum.ui;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.packs.resources.IoSupplier;

public final class WindowIcon {
    private WindowIcon() {
    }

    static final int[] SIZES = {256, 128, 64, 32};

    public static List<IoSupplier<InputStream>> icons(List<IoSupplier<InputStream>> vanilla) {
        List<IoSupplier<InputStream>> out = new ArrayList<>();
        for (int size : SIZES) {
            try (InputStream in = ClassLoader.getSystemResourceAsStream("vellum-window/vellum-" + size + ".png")) {
                if (in == null) {
                    return vanilla;
                }
                byte[] png = in.readAllBytes();
                out.add(() -> new ByteArrayInputStream(png));
            } catch (IOException e) {
                return vanilla;
            }
        }
        return out;
    }
}
