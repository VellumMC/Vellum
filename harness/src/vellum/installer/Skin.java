package vellum.installer;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.Image;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.net.URL;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollBar;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicComboPopup;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.ComboPopup;

final class Skin {
    private static volatile Palette palette = Palette.DARK;

    private Skin() {
    }

    static Palette pal() {
        return palette;
    }

    static void use(Palette p) {
        palette = p;
    }

    static Graphics2D quality(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        return g2;
    }

    static int unit(JComponent c) {
        return Math.max(1, Math.round(c.getFontMetrics(c.getFont()).getHeight() / 16f));
    }

    static void ring(Graphics2D g, float x, float y, float w, float h, float arc) {
        g.setColor(pal().violet);
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Float(x - 1, y - 1, w + 2, h + 2, arc + 2, arc + 2));
    }

    static void gradient(Graphics2D g, float x, float y, float w, float h, float arc) {
        g.setPaint(new GradientPaint(x, 0, pal().violet, x + w, 0, pal().blue));
        g.fill(new RoundRectangle2D.Float(x, y, w, h, arc, arc));
    }

    static final class Logo extends JComponent {
        private final Image image;
        
        Logo(URL url, int size) {
            this.image = url == null ? null : new ImageIcon(url).getImage();
            setPreferredSize(new Dimension(size, size));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (image == null) {
                return;
            }
            Graphics2D g2 = quality(g);
            g2.drawImage(image, 0, 0, getWidth(), getHeight(), null);
            g2.dispose();
        }
    }

    static class Card extends JPanel {
        private final boolean raised;

        Card(boolean raised) {
            this.raised = raised;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            float a = 4f * unit(this);
            g2.setColor(raised ? pal().raised : pal().panel);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), a * 2, a * 2));
            g2.setColor(pal().line);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, a * 2, a * 2));
            g2.dispose();
        }
    }

    static class Button extends JButton {
        enum Style {
            PRIMARY, FLAT, LINK
        }

        private final Style style;
        private boolean hover;

        Button(String text, Style style) {
            super(text);
            this.style = style;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setMargin(new Insets(0, 0, 0, 0));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            int u = unit(this);
            int pad = style == Style.LINK ? 2 * u : 16 * u;
            return new Dimension(fm.stringWidth(getText()) + 2 * pad, fm.getHeight() + (style == Style.LINK ? 4 * u : 14 * u));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            int w = getWidth();
            int h = getHeight();
            float arc = h / 2f;
            Palette p = pal();
            boolean on = isEnabled();
            Color fg;
            if (style == Style.PRIMARY) {
                if (on) {
                    gradient(g2, 0, 0, w, h, arc);
                    if (getModel().isPressed()) {
                        g2.setColor(new Color(0, 0, 0, 50));
                        g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                    } else if (hover) {
                        g2.setColor(new Color(255, 255, 255, 40));
                        g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                    }
                } else {
                    g2.setColor(p.line);
                    g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                }
                fg = on ? p.onAccent : p.muted;
            } else if (style == Style.FLAT) {
                g2.setColor(getModel().isPressed() ? p.line : hover ? Palette.mix(p.raised, p.violet, 0.15) : p.raised);
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                g2.setColor(p.line);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, arc, arc));
                fg = on ? p.text : p.muted;
            } else {
                fg = on ? (hover ? p.blue : p.violet) : p.muted;
            }
            if (isFocusOwner()) {
                if (style == Style.LINK) {
                    g2.setColor(p.violet);
                    g2.setStroke(new BasicStroke(2f));
                    g2.draw(new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 8, 8));
                } else {
                    ring(g2, 1.5f, 1.5f, w - 3, h - 3, arc);
                }
            }
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(fg);
            int tx = (w - fm.stringWidth(getText())) / 2;
            int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(getText(), tx, ty);
            if (style == Style.LINK) {
                g2.drawLine(tx, ty + 2, tx + fm.stringWidth(getText()), ty + 2);
            }
            g2.dispose();
        }
    }

    static class Field extends JTextField {
        private Palette applied;

        Field(int columns) {
            super(columns);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            float arc = getHeight() / 2.5f;
            g2.setColor(pal().background);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
            g2.setColor(pal().line);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, arc, arc));
            if (isFocusOwner()) {
                ring(g2, 1.5f, 1.5f, getWidth() - 3, getHeight() - 3, arc);
            }
            g2.dispose();
            if (applied != pal()) {
                applied = pal();
                setForeground(applied.text);
                setCaretColor(applied.violet);
                setSelectionColor(Palette.mix(applied.background, applied.violet, 0.5));
                setSelectedTextColor(applied.text);
            }
            super.paintComponent(g);
        }
    }

    static class Combo<T> extends JComboBox<T> {
        Combo() {
            setOpaque(false);
            setUI(new ComboUi());
            setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 4));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setRenderer(new Renderer<>());
            setMaximumRowCount(8);
        }

        @Override
        public void updateUI() {
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            float arc = getHeight() / 2.5f;
            g2.setColor(pal().background);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
            g2.setColor(pal().line);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, arc, arc));
            if (isFocusOwner()) {
                ring(g2, 1.5f, 1.5f, getWidth() - 3, getHeight() - 3, arc);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static final class Renderer<T> extends JLabel implements ListCellRenderer<T> {
        Renderer() {
            setOpaque(true);
            setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
        }

        @Override
        public java.awt.Component getListCellRendererComponent(JList<? extends T> list, T value, int index, boolean selected, boolean focus) {
            setText(value == null ? "" : value.toString());
            setFont(Fonts.body(13f, false));
            if (index >= 0) {
                setBackground(selected ? Palette.mix(pal().panel, pal().violet, 0.35) : pal().panel);
            } else {
                setBackground(pal().background);
            }
            setForeground(pal().text);
            setOpaque(index >= 0);
            return this;
        }
    }

    static final class ComboUi extends BasicComboBoxUI {
        @Override
        protected JButton createArrowButton() {
            JButton b = new JButton() {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = quality(g);
                    g2.setColor(pal().muted);
                    g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    float cx = getWidth() / 2f;
                    float cy = getHeight() / 2f;
                    Path2D p = new Path2D.Float();
                    p.moveTo(cx - 4, cy - 2);
                    p.lineTo(cx, cy + 2);
                    p.lineTo(cx + 4, cy - 2);
                    g2.draw(p);
                    g2.dispose();
                }
            };
            b.setOpaque(false);
            b.setBorderPainted(false);
            b.setContentAreaFilled(false);
            b.setFocusable(false);
            b.setPreferredSize(new Dimension(28, 20));
            return b;
        }

        @Override
        public void paintCurrentValueBackground(Graphics g, java.awt.Rectangle bounds, boolean hasFocus) {
        }

        @Override
        protected ComboPopup createPopup() {
            return new BasicComboPopup(comboBox) {
                @Override
                public void show() {
                    list.setBackground(pal().panel);
                    list.setForeground(pal().text);
                    setBorder(BorderFactory.createLineBorder(pal().line));
                    super.show();
                }
            };
        }
    }

    static class Check extends JCheckBox {
        Check(String text) {
            super(text);
            setOpaque(false);
            setFocusPainted(false);
            setIcon(new BoxIcon(false));
            setSelectedIcon(new BoxIcon(true));
            setIconTextGap(10);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g) {
            setForeground(isEnabled() ? pal().text : pal().muted);
            super.paintComponent(g);
        }
    }

    static class Radio extends JRadioButton {
        Radio(String text, boolean selected) {
            super(text, selected);
            setOpaque(false);
            setFocusPainted(false);
            setIcon(new DotIcon(false));
            setSelectedIcon(new DotIcon(true));
            setIconTextGap(10);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g) {
            setForeground(isEnabled() ? pal().text : pal().muted);
            super.paintComponent(g);
        }
    }

    private record BoxIcon(boolean on) implements Icon {
        public int getIconWidth() {
            return 20;
        }

        public int getIconHeight() {
            return 20;
        }

        public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
            Graphics2D g2 = quality(g);
            g2.translate(x, y);
            RoundRectangle2D box = new RoundRectangle2D.Float(1.5f, 1.5f, 17, 17, 6, 6);
            if (on) {
                gradient(g2, 1.5f, 1.5f, 17, 17, 6);
                g2.setColor(pal().onAccent);
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D p = new Path2D.Float();
                p.moveTo(5.5, 10.5);
                p.lineTo(8.5, 13.5);
                p.lineTo(14.5, 6.5);
                g2.draw(p);
            } else {
                g2.setColor(pal().background);
                g2.fill(box);
                g2.setColor(pal().muted);
                g2.setStroke(new BasicStroke(1.4f));
                g2.draw(box);
            }
            if (c.isFocusOwner()) {
                g2.setColor(pal().violet);
                g2.setStroke(new BasicStroke(2f));
                g2.draw(new RoundRectangle2D.Float(-0.5f, -0.5f, 21, 21, 8, 8));
            }
            g2.dispose();
        }
    }

    private record DotIcon(boolean on) implements Icon {
        public int getIconWidth() {
            return 20;
        }

        public int getIconHeight() {
            return 20;
        }

        public void paintIcon(java.awt.Component c, Graphics g, int x, int y) {
            Graphics2D g2 = quality(g);
            g2.translate(x, y);
            g2.setColor(pal().background);
            g2.fill(new Ellipse2D.Float(1.5f, 1.5f, 17, 17));
            g2.setColor(on ? pal().violet : pal().muted);
            g2.setStroke(new BasicStroke(1.6f));
            g2.draw(new Ellipse2D.Float(1.5f, 1.5f, 17, 17));
            if (on) {
                g2.setPaint(new GradientPaint(5, 5, pal().violet, 15, 15, pal().blue));
                g2.fill(new Ellipse2D.Float(5.5f, 5.5f, 9, 9));
            }
            if (c.isFocusOwner()) {
                g2.setColor(pal().violet);
                g2.setStroke(new BasicStroke(2f));
                g2.draw(new Ellipse2D.Float(-0.5f, -0.5f, 21, 21));
            }
            g2.dispose();
        }
    }

    static final class Tabs extends JComponent {
        private final String[] names;
        private int selected;
        private final IntConsumer onChange;

        Tabs(String[] names, IntConsumer onChange) {
            this.names = names;
            this.onChange = onChange;
            setFocusable(true);
            setOpaque(false);
            setFont(Fonts.body(13f, true));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    select(Math.min(names.length - 1, Math.max(0, e.getX() * names.length / Math.max(1, getWidth()))));
                }
            });
            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    int k = e.getKeyCode();
                    if (k == KeyEvent.VK_LEFT || k == KeyEvent.VK_UP) {
                        select(Math.max(0, selected - 1));
                    } else if (k == KeyEvent.VK_RIGHT || k == KeyEvent.VK_DOWN) {
                        select(Math.min(names.length - 1, selected + 1));
                    }
                }
            });
            getAccessibleContext().setAccessibleName("Client or Server");
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                };
            }
            return accessibleContext;
        }

        void select(int index) {
            if (index != selected) {
                selected = index;
                repaint();
                onChange.accept(index);
            }
        }

        int selected() {
            return selected;
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            int u = unit(this);
            return new Dimension(names.length * (fm.stringWidth("Server") + 40 * u), fm.getHeight() + 16 * u);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            Palette p = pal();
            int w = getWidth();
            int h = getHeight();
            float arc = h;
            g2.setColor(p.background);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
            g2.setColor(p.line);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, arc, arc));
            float seg = (w - 6f) / names.length;
            gradient(g2, 3 + seg * selected, 3, seg, h - 6, arc);
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            for (int i = 0; i < names.length; i++) {
                g2.setColor(i == selected ? p.onAccent : p.muted);
                int tx = Math.round(3 + seg * i + (seg - fm.stringWidth(names[i])) / 2f);
                g2.drawString(names[i], tx, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            if (isFocusOwner()) {
                ring(g2, 1.5f, 1.5f, w - 3, h - 3, arc);
            }
            g2.dispose();
        }
    }

    static final class Bar extends JProgressBar {
        Bar() {
            super(0, 1000);
            setOpaque(false);
            setStringPainted(true);
            setBorderPainted(false);
            setFont(Fonts.body(12f, true));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            int w = getWidth();
            int h = getHeight();
            float arc = h;
            Palette p = pal();
            g2.setColor(p.background);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
            g2.setColor(p.line);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, arc, arc));
            float frac = (float) (getValue() - getMinimum()) / (getMaximum() - getMinimum());
            if (frac > 0) {
                float fw = Math.max(h, (w - 4f) * frac);
                gradient(g2, 2, 2, Math.min(fw, w - 4f), h - 4f, h - 4f);
            }
            String s = getString();
            if (s != null && !s.isEmpty()) {
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(frac > 0.5f ? p.onAccent : p.muted);
                g2.drawString(s, (w - fm.stringWidth(s)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            }
            g2.dispose();
        }
    }

    static final class Message extends JPanel {
        private final JLabel title = new JLabel();
        private final JTextArea body = new JTextArea();
        private boolean ok = true;

        Message() {
            super(new java.awt.BorderLayout(0, 4));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 12));
            title.setFont(Fonts.body(14f, true));
            body.setEditable(false);
            body.setOpaque(false);
            body.setLineWrap(true);
            body.setWrapStyleWord(true);
            body.setFont(Fonts.body(12f, false));
            body.setBorder(null);
            body.setRows(3);
            javax.swing.JScrollPane sp = new javax.swing.JScrollPane(body);
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUI(new ThinScroll());
            sp.setPreferredSize(new Dimension(100, 64));
            add(title, java.awt.BorderLayout.NORTH);
            add(sp, java.awt.BorderLayout.CENTER);
            setVisible(false);
        }

        void show(boolean ok, String heading, String text) {
            this.ok = ok;
            title.setText(heading);
            body.setText(text);
            body.setCaretPosition(0);
            restyle();
            setVisible(true);
            revalidate();
            repaint();
        }

        void restyle() {
            Color accent = ok ? pal().success : pal().error;
            title.setForeground(accent);
            body.setForeground(pal().text);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = quality(g);
            Color accent = ok ? pal().success : pal().error;
            g2.setColor(Palette.mix(pal().panel, accent, pal().dark ? 0.12 : 0.08));
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 16, 16));
            g2.setColor(accent);
            g2.fill(new RoundRectangle2D.Float(0, 0, 6, getHeight(), 6, 6));
            g2.dispose();
        }
    }

    static final class ThinScroll extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
        }

        private static JButton none() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            return b;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return none();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return none();
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, java.awt.Rectangle r) {
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, java.awt.Rectangle r) {
            if (r.isEmpty() || !((JScrollBar) c).isEnabled()) {
                return;
            }
            Graphics2D g2 = quality(g);
            g2.setColor(pal().line);
            g2.fill(new RoundRectangle2D.Float(r.x + 2, r.y + 2, r.width - 4, r.height - 4, r.width - 4, r.width - 4));
            g2.dispose();
        }
    }
}
