package vellum.installer.ui;

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URL;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import vellum.installer.Bundled;
import vellum.installer.Catalog;
import vellum.installer.Hosts;
import vellum.installer.Palette;
import vellum.installer.ThemeDetect;

public final class InstallerFrame {
    private InstallerFrame() {
    }

    public static void open() {
        boolean dark = ThemeDetect.dark(ThemeDetect.mode(), System.getProperty("os.name", ""), ThemeDetect.system());
        java.awt.EventQueue.invokeLater(() -> build(dark));
    }

    private static void build(boolean dark) {
        Scene scene = new Scene();
        scene.setPalette(Palette.of(dark), false);
        Executor worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "installer-worker");
            t.setDaemon(true);
            return t;
        });
        Hosts hosts = Hosts.fromEnvironment();
        Bundled bundled = Bundled.fromResources();
        AppView view = new AppView(scene, hosts, bundled, worker, vellum.installer.PrismLocator.Env.system());
        javax.swing.Timer poll = new javax.swing.Timer(3000, e -> view.pollRunning());
        poll.setCoalesce(true);
        scene.resize(AppView.WIDTH, AppView.HEIGHT);
        view.refreshThemeLabel();
        ViewCanvas canvas = new ViewCanvas(scene);
        canvas.setPreferredSize(new Dimension((int) AppView.WIDTH, (int) AppView.HEIGHT));
        Frame frame = new Frame("Vellum Installer");
        frame.setBackground(Palette.of(dark).background);
        frame.add(canvas);
        frame.setMinimumSize(new Dimension((int) AppView.MIN_WIDTH, (int) AppView.MIN_HEIGHT));
        URL logo = InstallerFrame.class.getResource("/logo.png");
        if (logo != null) {
            frame.setIconImage(java.awt.Toolkit.getDefaultToolkit().getImage(logo));
        }
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                poll.stop();
                canvas.stop();
                frame.dispose();
                System.exit(0);
            }
        });
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        canvas.requestFocusInWindow();
        view.refreshPrism();
        poll.start();
        view.loadCatalog((h, b, warn) -> Catalog.load(h, b, false, AppView.AGENT, warn));
    }
}
