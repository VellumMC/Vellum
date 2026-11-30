package vellum.installer.ui;

import java.awt.Canvas;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import javax.swing.Timer;

public final class ViewCanvas extends Canvas implements Scene.Host {
    private final Scene scene;
    private BufferedImage back;
    private double backScale = 1;
    private final Timer fast;
    private final Timer blink;
    private long last;

    public ViewCanvas(Scene scene) {
        this.scene = scene;
        scene.setHost(this);
        scene.setClipboard(system());
        setIgnoreRepaint(false);
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        fast = new Timer(16, e -> frame());
        fast.setCoalesce(true);
        blink = new Timer((int) Scene.BLINK_MILLIS, e -> {
            if (scene.needsBlink()) {
                scene.tick(Scene.BLINK_MILLIS);
            } else {
                sync();
            }
        });
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                scene.mouseMove(e.getX(), e.getY());
                cursor();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                scene.mouseMove(e.getX(), e.getY());
            }

            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (e.getButton() == MouseEvent.BUTTON1) {
                    scene.mouseDown(e.getX(), e.getY(), e.getClickCount(), e.isShiftDown());
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) {
                    scene.mouseUp(e.getX(), e.getY());
                    cursor();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                scene.mouseExit();
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                scene.wheel(e.getX(), e.getY(), (float) e.getPreciseWheelRotation());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                boolean ctrl = e.isControlDown() || e.isMetaDown();
                scene.key(new Key(e.getKeyCode(), e.getKeyChar(), e.isShiftDown(), ctrl, e.isAltDown()));
            }

            @Override
            public void keyTyped(KeyEvent e) {
                if (!e.isControlDown() && !e.isMetaDown() && !e.isAltDown() || e.isAltGraphDown()) {
                    scene.typed(e.getKeyChar());
                }
            }
        });
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                changed();
            }
        });
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                scene.resize(getWidth(), getHeight());
            }
        });
    }

    private void cursor() {
        int c = scene.cursor();
        Cursor want = Cursor.getPredefinedCursor(c);
        if (getCursor().getType() != want.getType()) {
            setCursor(want);
        }
    }

    private static ClipboardAccess system() {
        return new ClipboardAccess() {
            public String get() {
                try {
                    var cb = Toolkit.getDefaultToolkit().getSystemClipboard();
                    return cb.isDataFlavorAvailable(DataFlavor.stringFlavor) ? (String) cb.getData(DataFlavor.stringFlavor) : "";
                } catch (Exception | Error e) {
                    return "";
                }
            }

            public void set(String text) {
                try {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
                } catch (Exception | Error ignored) {
                }
            }
        };
    }

    @Override
    public void changed() {
        sync();
        repaint();
    }

    @Override
    public void post(Runnable r) {
        java.awt.EventQueue.invokeLater(r);
    }

    private void sync() {
        if (scene.animating()) {
            if (!fast.isRunning()) {
                last = System.nanoTime();
                fast.start();
            }
        } else if (fast.isRunning()) {
            fast.stop();
        }
        if (scene.needsBlink()) {
            if (!blink.isRunning()) {
                blink.start();
            }
        } else if (blink.isRunning()) {
            blink.stop();
        }
    }

    private void frame() {
        long now = System.nanoTime();
        long ms = Math.max(1, Math.min(100, (now - last) / 1_000_000L));
        last = now;
        scene.tick(ms);
        if (!scene.animating()) {
            fast.stop();
        }
    }

    double scale() {
        var gc = getGraphicsConfiguration();
        double s = gc == null ? 1.0 : gc.getDefaultTransform().getScaleX();
        return s <= 0 ? 1.0 : s;
    }

    @Override
    public void update(Graphics g) {
        paint(g);
    }

    @Override
    public void paint(Graphics g) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        double s = scale();
        int pw = (int) Math.ceil(w * s);
        int ph = (int) Math.ceil(h * s);
        if (back == null || back.getWidth() != pw || back.getHeight() != ph || backScale != s) {
            back = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
            backScale = s;
        }
        Graphics2D bg = back.createGraphics();
        bg.scale(s, s);
        scene.render(bg);
        bg.dispose();
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(back, 0, 0, w, h, null);
        Toolkit.getDefaultToolkit().sync();
    }

    public void stop() {
        fast.stop();
        blink.stop();
    }
}
