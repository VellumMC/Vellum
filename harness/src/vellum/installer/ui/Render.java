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
import vellum.installer.PrismLocator;
import vellum.installer.PrismPatcher;
import vellum.installer.PrismProcs;

public final class Render {
    public record Options(Path out, boolean dark, int tab, String state, double scale, String hover, String focus, int width, int height,
            Path browseDir) {
    }

    static final List<String> STATES = List.of("idle", "busy", "success", "error", "browse", "dropdown", "prism-none", "prism-found", "prism-patched", "prism-blocked", "prism-appimage-ready", "prism-appimage-running", "prism-appimage-patched");
    private static final List<Path> TEMP = new java.util.ArrayList<>();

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
        return "Render: --render out.png [--theme dark|light] [--tab client|server] [--state idle|busy|success|error|browse|dropdown|prism-none|prism-found|prism-patched|prism-blocked|prism-appimage-ready|prism-appimage-running|prism-appimage-patched] "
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
        if (!STATES.contains(state)) {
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
        PrismLocator.Env env = fixture(o.state());
        AppView view = new AppView(scene, Hosts.standard(), bundled, Runnable::run, env);
        scene.resize(o.width(), o.height());
        view.setCatalog(Demo.catalog(bundled));
        view.refreshThemeLabel();
        view.log.add("Reading the version list...");
        view.log.add("Ready.");
        view.tabs.select(o.tab());
        if (o.state().startsWith("prism-")) {
            view.tabs.select(0);
            view.prism.choose();
            view.setPrism(PrismLocator.detect(env), null);
        }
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
            case "prism-appimage-patched" -> {
                PrismLocator.Candidate c = v.selectedPrism();
                Path dir = c.program().getParent();
                v.bar.set(1f, "Done");
                v.log.add("Patching " + c.program() + " for Vellum 0.2.0...");
                v.log.add("Wrote patched program: " + dir.resolve("PrismLauncher-Vellum/squashfs-root/shared/bin/prismlauncher"));
                v.log.add("Wrote backup of the original: " + dir.resolve("PrismLauncher-Vellum/squashfs-root/shared/bin/prismlauncher.vellum-orig"));
                v.log.add("Wrote launcher script: " + dir.resolve("Prism-Vellum.sh"));
                v.message.show(Message.Kind.SUCCESS, "Patched Prism for Vellum 0.2.0", "Start Prism with ~/Applications/PrismLauncher/Prism-Vellum.sh or the menu entry "
                        + "Prism Launcher (Vellum). Details are in the log.");
            }
            default -> {
            }
        }
        s.relayout();
    }

    public static synchronized void cleanup() {
        for (Path p : TEMP) {
            try (var s = Files.walk(p)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        TEMP.clear();
    }

    private static Path program(Path dir, String rel) throws IOException {
        Path f = dir.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.write(f, Demo.binary());
        f.toFile().setExecutable(true);
        return f;
    }

    private static synchronized PrismLocator.Env fixture(String state) {
        try {
            Path root = Files.createTempDirectory("vr");
            TEMP.add(root);
            Path home = Files.createDirectories(root.resolve("home"));
            PrismLocator.Env env = PrismLocator.Env.of("Linux", home, Files.createDirectories(root.resolve("root")), java.util.Map.of());
            switch (state) {
                case "prism-found", "prism-patched" -> {
                    Files.createDirectories(home.resolve(".local/share/PrismLauncher/instances"));
                    Path main = program(home, "PrismLauncher/bin/prismlauncher");
                    program(home, "Downloads/squashfs-root/shared/bin/prismlauncher");
                    if (state.equals("prism-patched")) {
                        PrismPatcher.patch(main, "render");
                    }
                }
                case "prism-appimage-ready", "prism-appimage-running", "prism-appimage-patched" -> {
                    Path dir = Files.createDirectories(home.resolve("Applications/PrismLauncher"));
                    Path img = dir.resolve("PrismLauncher-Linux-x86_64.AppImage");
                    Files.write(img, Demo.appImage());
                    img.toFile().setExecutable(true);
                    Path data = Files.createDirectories(dir.resolve("data"));
                    Path apps = Files.createDirectories(home.resolve(".local/share/applications"));
                    Files.writeString(apps.resolve("org.prismlauncher.PrismLauncher.desktop"), "[Desktop Entry]\nName=Prism Launcher\nExec=\"" + img
                            + "\" -d \"" + data + "\" %U\nIcon=prismlauncher\nCategories=Game;\n");
                    env = env.withRunner(Demo.fakeExtract());
                    if (state.equals("prism-appimage-running")) {
                        PrismProcs.Proc runtime = new PrismProcs.Proc(100, 1, List.of(img.toString(), "-d", data.toString()), img, home);
                        PrismProcs.Proc child = new PrismProcs.Proc(101, 100, List.of("/tmp/.mount_PrismLabcdef/bin/prismlauncher", "-d", data.toString()), null, home);
                        env = env.withProcs(() -> List.of(runtime, child));
                    }
                    if (state.equals("prism-appimage-patched")) {
                        vellum.installer.Bundled b = new vellum.installer.Bundled("0.2.0", List.of("26.3"),
                                () -> new java.io.ByteArrayInputStream("demo client".getBytes()), () -> new java.io.ByteArrayInputStream("demo server".getBytes()));
                        PrismLocator.Candidate c = PrismLocator.detect(env).get(0);
                        vellum.installer.PrismFlow.patch(Hosts.standard(), "render", c, b.pick(null), env, vellum.installer.PrismFlow.DEFAULTS,
                                vellum.installer.Progress.NONE);
                    }
                }
                case "prism-blocked" -> {
                    Files.createDirectories(home.resolve("Downloads"));
                    Files.createDirectories(home.resolve(".local/share/flatpak/app/org.prismlauncher.PrismLauncher"));
                }
                default -> {
                }
            }
            return env;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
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
        Scene scene;
        BufferedImage img;
        try {
            scene = scene(o);
            img = image(scene, o.scale());
        } finally {
            cleanup();
        }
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
