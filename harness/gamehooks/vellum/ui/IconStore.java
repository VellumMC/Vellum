package vellum.ui;

import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

public final class IconStore {
    private IconStore() {
    }

    static final int SIZE = 64;
    static final int MAX_EDGE = 1024;

    public record Icon(Identifier id, int width, int height) {
    }

    static final Map<String, Icon> CACHE = new HashMap<>();
    static int counter;

    static Icon register(String key, NativeImage image) {
        Identifier id = Identifier.fromNamespaceAndPath("vellum", "icon/" + (counter++));
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "vellum " + key, image));
        Icon icon = new Icon(id, image.getWidth(), image.getHeight());
        CACHE.put(key, icon);
        return icon;
    }

    static NativeImage rasterize(int[] grid) {
        NativeImage img = new NativeImage(SIZE, SIZE, true);
        int cell = SIZE / 8;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                img.setPixelABGR(x, y, abgr(grid[(y / cell) * 8 + x / cell]));
            }
        }
        return img;
    }

    static int abgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
    }

    static NativeImage fromFile(Path file) {
        return fromFile(file, 256 << 10);
    }

    static NativeImage fromFile(Path file, int limit) {
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= limit) {
                return check(NativeImage.read(Files.readAllBytes(file)));
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    static NativeImage check(NativeImage img) {
        if (img.getWidth() < 8 || img.getHeight() < 8 || img.getWidth() > MAX_EDGE || img.getHeight() > MAX_EDGE) {
            img.close();
            return null;
        }
        return shrink(img);
    }

    static NativeImage shrink(NativeImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int edge = Math.max(w, h);
        if (edge <= SIZE) {
            return src;
        }
        int dw = Math.max(1, w * SIZE / edge);
        int dh = Math.max(1, h * SIZE / edge);
        NativeImage out = new NativeImage(dw, dh, true);
        for (int y = 0; y < dh; y++) {
            int y0 = y * h / dh;
            int y1 = Math.max(y0 + 1, (y + 1) * h / dh);
            for (int x = 0; x < dw; x++) {
                int x0 = x * w / dw;
                int x1 = Math.max(x0 + 1, (x + 1) * w / dw);
                long a = 0;
                long r = 0;
                long g = 0;
                long b = 0;
                for (int sy = y0; sy < y1; sy++) {
                    for (int sx = x0; sx < x1; sx++) {
                        int p = src.getPixel(sx, sy);
                        int pa = p >>> 24;
                        a += pa;
                        r += (long) pa * ((p >> 16) & 0xFF);
                        g += (long) pa * ((p >> 8) & 0xFF);
                        b += (long) pa * (p & 0xFF);
                    }
                }
                int n = (y1 - y0) * (x1 - x0);
                int oa = (int) (a / n);
                int or = a == 0 ? 0 : (int) (r / a);
                int og = a == 0 ? 0 : (int) (g / a);
                int ob = a == 0 ? 0 : (int) (b / a);
                out.setPixel(x, y, (oa << 24) | (or << 16) | (og << 8) | ob);
            }
        }
        src.close();
        return out;
    }

    public static Icon loader(String loader) {
        String norm = LoaderIcons.normalize(loader);
        Icon cached = CACHE.get("loader/" + norm);
        if (cached != null) {
            return cached;
        }
        NativeImage img = fromFile(Path.of(".vellum/icons/" + norm + ".png"));
        if (img == null) {
            try (java.io.InputStream in = ClassLoader.getSystemResourceAsStream("vellum-icons/" + norm + ".png")) {
                img = in == null ? null : check(NativeImage.read(in.readNBytes(256 << 10)));
            } catch (Exception e) {
                img = null;
            }
        }
        String bundled = System.getProperty("vellum.icons");
        if (img == null && bundled != null) {
            img = fromFile(Path.of(bundled, norm + ".png"));
        }
        return register("loader/" + norm, img != null ? img : rasterize(LoaderIcons.loaderGrid(norm)));
    }

    public static Icon logo() {
        Icon found = CACHE.get("logo");
        if (found != null) {
            return found;
        }
        NativeImage img = null;
        try (java.io.InputStream in = ClassLoader.getSystemResourceAsStream("vellum-window/vellum-32.png")) {
            img = in == null ? null : check(NativeImage.read(in.readNBytes(256 << 10)));
        } catch (Exception e) {
            img = null;
        }
        return register("logo", img != null ? img : rasterize(LoaderIcons.loaderGrid("vellum")));
    }

    public static Icon mod(net.fabricmc.loader.api.ModContainer mod) {
        String id = mod.getMetadata().getId();
        Icon found = CACHE.get("mod/" + id);
        if (found != null) {
            return found;
        }
        Path file = mod.getMetadata().getIconPath(64).flatMap(mod::findPath).orElse(null);
        NativeImage img = file == null ? null : fromFile(file, 1 << 20);
        return register("mod/" + id, img != null ? img : rasterize(LoaderIcons.packGrid(id)));
    }

    public static Icon pack(String id, String iconBase64) {
        String key = "pack/" + id + "/" + iconBase64.hashCode();
        Icon found = CACHE.get(key);
        if (found != null) {
            return found;
        }
        NativeImage img = null;
        if (!iconBase64.isEmpty() && iconBase64.length() < 64_000) {
            try {
                img = check(NativeImage.read(Base64.getDecoder().decode(iconBase64)));
            } catch (Exception e) {
                img = null;
            }
        }
        return register(key, img != null ? img : rasterize(LoaderIcons.packGrid(id)));
    }

    static final Map<String, byte[]> FETCHED = new java.util.concurrent.ConcurrentHashMap<>();
    static final java.util.Set<String> REQUESTED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** An icon from Modrinth's image host: null until it has been fetched in the background. */
    public static Icon remote(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        Icon found = CACHE.get("url/" + url);
        if (found != null) {
            return found;
        }
        byte[] data = FETCHED.remove(url);
        if (data != null) {
            NativeImage img;
            try {
                img = check(NativeImage.read(data));
            } catch (Exception e) {
                img = null;
            }
            return register("url/" + url, img != null ? img : rasterize(LoaderIcons.packGrid(url)));
        }
        if (REQUESTED.add(url)) {
            Background.run("vellum-icon", () -> {
                try {
                    java.net.URI uri = vellum.pack.HostPolicy.MODRINTH.check(url);
                    var c = (java.net.HttpURLConnection) uri.toURL().openConnection();
                    c.setInstanceFollowRedirects(false);
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent", "vellum-loader/0.0.0");
                    if (c.getResponseCode() == 200) {
                        try (java.io.InputStream in = c.getInputStream()) {
                            byte[] b = in.readNBytes((512 << 10) + 1);
                            if (b.length <= 512 << 10) {
                                FETCHED.put(url, b);
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            });
        }
        return null;
    }

    public static void draw(GuiGraphicsExtractor g, Icon icon, int x, int y, int size) {
        int edge = Math.max(icon.width(), icon.height());
        int dw = Math.max(1, size * icon.width() / edge);
        int dh = Math.max(1, size * icon.height() / edge);
        int ox = x + (size - dw) / 2;
        int oy = y + (size - dh) / 2;
        g.blit(icon.id(), ox, oy, ox + dw, oy + dh, 0f, 1f, 0f, 1f);
    }
}
