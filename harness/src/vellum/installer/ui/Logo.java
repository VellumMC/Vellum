package vellum.installer.ui;

import java.awt.Image;
import java.net.URL;

public final class Logo extends Widget {
    private final Image image;

    public Logo(Scene scene, String id) {
        super(scene, id);
        URL url = Logo.class.getResource("/logo.png");
        Image img = null;
        if (url != null) {
            try {
                img = javax.imageio.ImageIO.read(url);
            } catch (java.io.IOException | RuntimeException e) {
                img = null;
            }
        }
        this.image = img;
    }

    public Image image() {
        return image;
    }

    @Override
    public void paint(Draw d) {
        if (image == null) {
            d.glow(x, y, w, h, w / 2f, d.c.violet, 8, 0.5f);
            d.gradient(x, y, w, h, w / 2f);
            return;
        }
        d.glow(x + 4, y + 4, w - 8, h - 8, w / 3f, d.c.violet, 14, d.c.dark ? 0.55f : 0.30f);
        d.image(image, x, y, w, h);
    }
}
