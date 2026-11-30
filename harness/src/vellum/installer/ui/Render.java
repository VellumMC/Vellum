package vellum.installer.ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import vellum.installer.Bundled;
import vellum.installer.Hosts;
import vellum.installer.Palette;

public final class Render {
    public record Options(Path out, boolean dark, int tab, String state, double scale, String hover, String focus, int width, int height,
            Path browseDir) {
    }

    private Render() {
    }

    public static boolean wants(String[] args) {
        for (String a : args) {
            if (a.equals("--render")) {
                return true;
            }
        }
        return false;
    }

    public static String usage() {
        return "Render: --render out.png [--theme dark|light] [--tab client|server] [--state idle|busy|success|error|browse|dropdown] "
                + "[--scale 1|2] [--hover id] [--focus id] [--size WxH] [--browse-dir folder]";
    }

    public static Options parse(String[] args) {
        Path out = null;
        boolean dark = true;
        int tab = 0;
        String state = "idle";
        double scale = 1;
        String hover = null;
        String focus = null;
        int w = (int) AppView.WIDTH;
        int h = (int) AppView.HEIGHT;
        Path browse = null;
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) {
                continue;
            }
            String v = i + 1 < args.length ? args[i + 1] : null;
            switch (a) {
                case "--render" -> out = Path.of(need(a, v));
                case "--theme" -> dark = !"light".equals(need(a, v));
                case "--tab" -> tab = "server".equals(need(a, v)) ? 1 : 0;
                case "--state" -> state = need(a, v);
                case "--scale" -> scale = Double.parseDouble(need(a, v));
                case "--hover" -> hover = need(a, v);
                case "--focus" -> focus = need(a, v);
                case "--browse-dir" -> browse = Path.of(need(a, v));
                case "--size" -> {
                    String[] p = need(a, v).toLowerCase().split("x");
                    w = Integer.parseInt(p[0]);
                    h = Integer.parseInt(p[1]);
                }
                default -> {
                    continue;
                }
            }
            i++;
        }
        if (out == null) {
            throw new IllegalArgumentException("--render needs an output file");
        }
        if (!List.of("idle", "busy", "success", "error", "browse", "dropdown").contains(state)) {
            throw new IllegalArgumentException("unknown state " + state);
        }
        if (scale < 1 || scale > 4) {
            throw new IllegalArgumentException("--scale must be between 1 and 4");
        }
        return new Options(out, dark, tab, state, scale, hover, focus, w, h, browse);
    }

    private static String need(String flag, String v) {
        if (v == null || v.startsWith("--")) {
            throw new IllegalArgumentException(flag + " needs a value");
        }
        return v;
    }

    public static Scene scene(Options o) {
        Scene scene = new Scene();
        scene.setPalette(Palette.of(o.dark()), false);
        Bundled bundled = Bundled.fromResources();
        AppView view = new AppView(scene, Hosts.standard(), bundled, Runnable::run);
        scene.resize(o.width(), o.height());
        view.setCatalog(Demo.catalog(bundled));
        view.refreshThemeLabel();
        view.log.add("Reading the version list...");
        view.log.add("Ready.");
        view.tabs.select(o.tab());
        scene.tick(5000);
        apply(view, o);
        scene.tick(5000);
        if (o.hover() != null) {
            Widget w = scene.find(o.hover());
            if (w == null) {
                throw new IllegalArgumentException("unknown widget " + o.hover());
            }
            w.setHoveredForRender(true);
        }
        if (o.focus() != null) {
            Widget w = scene.find(o.focus());
            if (w == null) {
                throw new IllegalArgumentException("unknown widget " + o.focus());
            }
            scene.setFocus(w);
        }
        scene.settle();
        return scene;
    }

    private static void apply(AppView v, Options o) {
        Scene s = v.scene();
        switch (o.state()) {
            case "busy" -> {
                v.install.setEnabled(false);
                v.bar.setBusy(true);
                v.bar.set(0.62f, "Downloading vellum-client-0.2.0.jar");
                v.log.add("Installing Vellum 0.2.0 for Minecraft 26.3...");
            }
            case "success" -> {
                v.bar.set(1f, "Done");
                String text = "Wrote client jar: ~/.minecraft/libraries/net/vellum/vellum-client/0.2.0/vellum-client-0.2.0.jar\n"
                        + "Wrote version file: ~/.minecraft/versions/vellum-0.2.0-26.3/vellum-0.2.0-26.3.json\n"
                        + "Wrote launcher profile \"Vellum\" in launcher_profiles.json: ~/.minecraft/launcher_profiles.json";
                v.log.add("Installing Vellum 0.2.0 for Minecraft 26.3...");
                v.log.add(text);
                v.message.show(Message.Kind.SUCCESS, "Installed Vellum 0.2.0 for Minecraft 26.3", text);
            }
            case "error" -> {
                v.bar.set(0.35f, "Failed");
                v.log.add("Installing Vellum 0.2.0 for Minecraft 26.3...");
                v.log.add("Error: ~/.minecraft/launcher_profiles.json is not valid JSON.");
                v.message.show(Message.Kind.ERROR, "The install failed",
                        "~/.minecraft/launcher_profiles.json is not valid JSON. Nothing was changed. Fix or remove the file and try again.");
            }
            case "browse" -> v.browser.open(o.browseDir() != null ? o.browseDir() : FolderModel.nearestFolder(v.tabs.selected() == 0
                    ? v.clientDir.text() : v.serverDir.text()), p -> {
            });
            case "dropdown" -> v.versions.openList();
            default -> {
            }
        }
        s.relayout();
    }

    public static BufferedImage image(Scene scene, double scale) {
        int w = (int) Math.ceil(scene.width() * scale);
        int h = (int) Math.ceil(scene.height() * scale);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(scale, scale);
        scene.render(g);
        g.dispose();
        return img;
    }

    public static void write(Options o) throws IOException {
        Scene scene = scene(o);
        BufferedImage img = image(scene, o.scale());
        Path parent = o.out().toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        if (!javax.imageio.ImageIO.write(img, "png", o.out().toFile())) {
            throw new IOException("no PNG writer available");
        }
    }

    public static int run(String[] args, java.io.PrintStream out, java.io.PrintStream err) {
        System.setProperty("java.awt.headless", "true");
        try {
            Options o = parse(args);
            write(o);
            out.println("Wrote " + o.out());
            return 0;
        } catch (IllegalArgumentException | IOException | UnsupportedOperationException e) {
            err.println("Error: " + e.getMessage());
            err.println(usage());
            return 2;
        }
    }

}
