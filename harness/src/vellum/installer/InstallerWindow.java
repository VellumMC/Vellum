package vellum.installer;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

final class InstallerWindow {
    private static final int WIDTH = 720;
    private static final int HEIGHT = 560;

    private final Hosts hosts = Hosts.fromEnvironment();
    private Catalog catalog;
    private final boolean startDark;
    private final List<Runnable> restyles = new ArrayList<>();

    private final JFrame frame = new JFrame("Vellum Installer");
    private final Skin.Combo<Pick> versions = new Skin.Combo<>();
    private final Skin.Combo<String> minecraft = new Skin.Combo<>();
    private final Skin.Check prereleases = new Skin.Check("Show prereleases");
    private final JPanel pages = new JPanel(new CardLayout());
    private Skin.Tabs tabs;
    private final Skin.Radio official = new Skin.Radio("Official Minecraft launcher", true);
    private final Skin.Radio prism = new Skin.Radio("Prism Launcher (export files)", false);
    private final Skin.Field clientDir = new Skin.Field(28);
    private final Skin.Field serverDir = new Skin.Field(28);
    private final Skin.Check eula = new Skin.Check("I have read and agree to the Minecraft EULA");
    private final Skin.Check download = new Skin.Check("Download the Minecraft server (server.jar) from Mojang if it is missing");
    private final Skin.Button install = new Skin.Button("Install", Skin.Button.Style.PRIMARY);
    private final Skin.Button theme = new Skin.Button("", Skin.Button.Style.FLAT);
    private final Skin.Bar bar = new Skin.Bar();
    private final Skin.Message message = new Skin.Message();
    private final JTextArea log = new JTextArea();
    private final JLabel chip = new JLabel(" ");
    private JLabel clientLabel;
    private boolean updating;

    private InstallerWindow(boolean dark) {
        this.startDark = dark;
    }

    static void open() {
        boolean dark = ThemeDetect.dark(ThemeDetect.mode(), System.getProperty("os.name", ""), ThemeDetect.system());
        SwingUtilities.invokeLater(() -> new InstallerWindow(dark).build());
    }

    private static GridBagConstraints cell(int x, int y, int w, double weight) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        c.gridwidth = w;
        c.anchor = GridBagConstraints.WEST;
        c.fill = weight > 0 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        c.weightx = weight;
        c.insets = new Insets(5, 5, 5, 5);
        return c;
    }

    private JLabel label(String text, int role) {
        JLabel l = new JLabel(text);
        l.setFont(Fonts.body(13f, false));
        restyles.add(() -> l.setForeground(role == 0 ? Skin.pal().text : role == 1 ? Skin.pal().muted : Skin.pal().gold));
        return l;
    }

    private JPanel plain(java.awt.LayoutManager lm) {
        JPanel p = new JPanel(lm);
        p.setOpaque(false);
        return p;
    }

    private Skin.Button browse(Skin.Field field) {
        Skin.Button b = new Skin.Button("Browse", Skin.Button.Style.FLAT);
        b.setFont(Fonts.body(13f, false));
        b.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(field.getText().isBlank() ? null : new java.io.File(field.getText()));
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                field.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        return b;
    }

    private void build() {
        Skin.use(Palette.of(startDark));
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setResizable(false);
        clientDir.setText(DefaultDirs.minecraft().toString());
        for (var f : new java.awt.Component[]{versions, minecraft, clientDir, serverDir}) {
            f.setFont(Fonts.body(13f, false));
        }
        for (var c : new javax.swing.AbstractButton[]{prereleases, official, prism, eula, download}) {
            c.setFont(Fonts.body(13f, false));
        }
        install.setFont(Fonts.body(14f, true));
        theme.setFont(Fonts.body(12f, false));

        JPanel root = new JPanel(new BorderLayout(0, 14)) {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Skin.pal().background);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        root.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

        java.net.URL logoUrl = InstallerWindow.class.getResource("/logo.png");
        JPanel head = plain(new BorderLayout(14, 0));
        head.add(new Skin.Logo(logoUrl, 56), BorderLayout.WEST);
        if (logoUrl != null) {
            frame.setIconImage(new ImageIcon(logoUrl).getImage());
        }
        JLabel title = new JLabel("Vellum Installer");
        title.setFont(Fonts.display(30f));
        restyles.add(() -> title.setForeground(Skin.pal().text));
        chip.setFont(Fonts.body(13f, true));
        restyles.add(() -> chip.setForeground(Skin.pal().gold));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(title);
        titles.add(chip);
        head.add(titles, BorderLayout.CENTER);
        JPanel headRight = plain(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        headRight.add(theme);
        head.add(headRight, BorderLayout.EAST);
        theme.addActionListener(e -> {
            Skin.use(Palette.of(!Skin.pal().dark));
            restyle();
        });

        Skin.Card card = new Skin.Card(false);
        card.setLayout(new BorderLayout(0, 12));
        card.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        JPanel pick = plain(new GridBagLayout());
        pick.add(label("Vellum version", 1), cell(0, 0, 1, 0));
        pick.add(versions, cell(1, 0, 1, 1));
        pick.add(label("Minecraft", 1), cell(2, 0, 1, 0));
        pick.add(minecraft, cell(3, 0, 1, 0.6));
        pick.add(prereleases, cell(0, 1, 4, 0));
        tabs = new Skin.Tabs(new String[]{"Client", "Server"}, i -> {
            ((CardLayout) pages.getLayout()).show(pages, i == 0 ? "client" : "server");
            refreshChip();
        });
        JPanel top = plain(new BorderLayout(0, 10));
        top.add(pick, BorderLayout.NORTH);
        JPanel tabRow = plain(new FlowLayout(FlowLayout.LEFT, 5, 0));
        tabRow.add(tabs);
        top.add(tabRow, BorderLayout.SOUTH);
        card.add(top, BorderLayout.NORTH);

        pages.setOpaque(false);
        ButtonGroup group = new ButtonGroup();
        group.add(official);
        group.add(prism);
        JPanel client = plain(new GridBagLayout());
        JPanel radios = plain(new FlowLayout(FlowLayout.LEFT, 0, 0));
        radios.add(official);
        radios.add(javax.swing.Box.createHorizontalStrut(24));
        radios.add(prism);
        client.add(radios, cell(0, 0, 3, 1));
        clientLabel = label("Game folder", 1);
        client.add(clientLabel, cell(0, 1, 1, 0));
        client.add(clientDir, cell(1, 1, 1, 1));
        client.add(browse(clientDir), cell(2, 1, 1, 0));
        official.addActionListener(e -> {
            clientLabel.setText("Game folder");
            clientDir.setText(DefaultDirs.minecraft().toString());
        });
        prism.addActionListener(e -> {
            clientLabel.setText("Output folder");
            clientDir.setText(Path.of(System.getProperty("user.home", "."), "vellum-prism").toString());
        });
        JPanel server = plain(new GridBagLayout());
        server.add(label("Server folder", 1), cell(0, 0, 1, 0));
        server.add(serverDir, cell(1, 0, 1, 1));
        server.add(browse(serverDir), cell(2, 0, 1, 0));
        JPanel eulaRow = plain(new FlowLayout(FlowLayout.LEFT, 0, 0));
        eulaRow.add(eula);
        Skin.Button link = new Skin.Button("Read the EULA", Skin.Button.Style.LINK);
        link.setFont(Fonts.body(13f, false));
        link.getAccessibleContext().setAccessibleDescription(ServerInstall.EULA_URL);
        link.addActionListener(e -> browseTo(ServerInstall.EULA_URL));
        eulaRow.add(javax.swing.Box.createHorizontalStrut(8));
        eulaRow.add(link);
        server.add(eulaRow, cell(0, 1, 3, 1));
        server.add(download, cell(0, 2, 3, 1));
        download.setEnabled(false);
        eula.addActionListener(e -> {
            download.setEnabled(eula.isSelected());
            if (!eula.isSelected()) {
                download.setSelected(false);
            }
        });
        pages.add(client, "client");
        pages.add(server, "server");
        card.add(pages, BorderLayout.CENTER);

        JPanel action = plain(new BorderLayout(14, 0));
        action.add(install, BorderLayout.WEST);
        bar.setPreferredSize(new Dimension(100, 30));
        action.add(bar, BorderLayout.CENTER);

        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setOpaque(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        restyles.add(() -> log.setForeground(Skin.pal().muted));
        JScrollPane scroll = new JScrollPane(log);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUI(new Skin.ThinScroll());
        Skin.Card logCard = new Skin.Card(false);
        logCard.setLayout(new BorderLayout());
        logCard.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 6));
        logCard.add(scroll, BorderLayout.CENTER);

        JPanel lower = plain(new BorderLayout(0, 10));
        lower.add(action, BorderLayout.NORTH);
        JPanel under = plain(new BorderLayout(0, 10));
        under.add(message, BorderLayout.NORTH);
        under.add(logCard, BorderLayout.CENTER);
        lower.add(under, BorderLayout.CENTER);

        root.add(head, BorderLayout.NORTH);
        JPanel body = plain(new BorderLayout(0, 14));
        body.add(card, BorderLayout.NORTH);
        body.add(lower, BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.getRootPane().setDefaultButton(install);
        frame.setSize(new Dimension(WIDTH, HEIGHT));
        frame.setLocationRelativeTo(null);

        versions.addActionListener(e -> {
            if (!updating) {
                fillMinecraft();
            }
        });
        minecraft.addActionListener(e -> refreshChip());
        prereleases.addActionListener(e -> fillVersions());
        install.addActionListener(e -> start());
        install.setEnabled(false);
        restyle();
        frame.setVisible(true);
        append("Reading the version list...");
        loadCatalog();
    }

    private void restyle() {
        for (Runnable r : restyles) {
            r.run();
        }
        theme.setText(Skin.pal().dark ? "Light theme" : "Dark theme");
        message.restyle();
        frame.getContentPane().repaint();
        frame.repaint();
    }

    private void refreshChip() {
        Pick p = (Pick) versions.getSelectedItem();
        String mc = (String) minecraft.getSelectedItem();
        if (p == null) {
            chip.setText(" ");
        } else {
            chip.setText("Version " + p.version() + (mc == null ? "" : " for Minecraft " + mc) + (tabs != null && tabs.selected() == 1 ? " (server)" : ""));
        }
    }

    private void browseTo(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return;
            }
        } catch (Exception ignored) {
        }
        append("Open this address in your browser: " + url);
    }

    private void append(String line) {
        log.append(line + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    private void loadCatalog() {
        new SwingWorker<Catalog, Void>() {
            private final StringBuffer notes = new StringBuffer();

            @Override
            protected Catalog doInBackground() throws Exception {
                return Catalog.load(hosts, Bundled.fromResources(), false, Cli.USER_AGENT, m -> notes.append(m).append('\n'));
            }

            @Override
            protected void done() {
                try {
                    catalog = get();
                    if (!notes.isEmpty()) {
                        append(notes.toString().strip());
                    }
                    fillVersions();
                    install.setEnabled(!catalog.empty());
                    append(catalog.empty() ? "No versions are available." : "Ready.");
                } catch (Exception e) {
                    Throwable t = e.getCause() == null ? e : e.getCause();
                    append("Error: " + t.getMessage());
                    message.show(false, "No versions found", String.valueOf(t.getMessage()));
                }
            }
        }.execute();
    }

    private void fillVersions() {
        if (catalog == null) {
            return;
        }
        Pick keep = (Pick) versions.getSelectedItem();
        updating = true;
        versions.removeAllItems();
        List<Pick> picks = catalog.picks(prereleases.isSelected());
        for (Pick p : picks) {
            versions.addItem(p);
        }
        Pick want = null;
        for (Pick p : picks) {
            if (keep != null && p.version().equals(keep.version())) {
                want = p;
            }
        }
        if (want == null) {
            want = catalog.preferred(prereleases.isSelected());
        }
        if (want != null) {
            versions.setSelectedItem(want);
        }
        updating = false;
        fillMinecraft();
    }

    private void fillMinecraft() {
        minecraft.removeAllItems();
        Pick p = (Pick) versions.getSelectedItem();
        if (p != null) {
            for (String m : p.minecraft()) {
                minecraft.addItem(m);
            }
        }
        refreshChip();
    }

    private void start() {
        Pick pick = (Pick) versions.getSelectedItem();
        String mc = (String) minecraft.getSelectedItem();
        if (pick == null || mc == null) {
            return;
        }
        boolean server = tabs.selected() == 1;
        boolean toPrism = !server && prism.isSelected();
        String dirText = (server ? serverDir : clientDir).getText().strip();
        message.setVisible(false);
        if (dirText.isEmpty()) {
            message.show(false, "Choose a folder", "Pick a folder first, then press Install.");
            return;
        }
        Path dir = Path.of(dirText);
        boolean accept = eula.isSelected();
        boolean fetchServer = server && accept && download.isSelected() && !ServerInstall.hasOfficialJar(dir);
        install.setEnabled(false);
        bar.setValue(0);
        bar.setString("");
        append("Installing Vellum " + pick.version() + " for Minecraft " + mc + "...");
        new SwingWorker<Report, Object[]>() {
            @Override
            protected Report doInBackground() throws Exception {
                Progress progress = (m, f) -> publish(new Object[]{m, f});
                if (server) {
                    return ServerInstall.install(hosts, Cli.USER_AGENT, pick, mc, dir, fetchServer, accept, progress);
                }
                return toPrism ? PrismExport.export(hosts, Cli.USER_AGENT, pick, mc, dir, progress)
                        : OfficialInstall.install(hosts, Cli.USER_AGENT, pick, mc, dir, progress);
            }

            @Override
            protected void process(List<Object[]> chunks) {
                Object[] last = chunks.get(chunks.size() - 1);
                bar.setValue((int) (((Double) last[1]) * 1000));
                bar.setString((String) last[0]);
            }

            @Override
            protected void done() {
                install.setEnabled(true);
                try {
                    Report r = get();
                    bar.setValue(1000);
                    bar.setString("Done");
                    append(r.text());
                    message.show(true, "Installed Vellum " + pick.version() + " for Minecraft " + mc, r.text());
                } catch (Exception e) {
                    Throwable t = e.getCause() == null ? e : e.getCause();
                    bar.setString("Failed");
                    append("Error: " + t.getMessage());
                    message.show(false, "The install failed", String.valueOf(t.getMessage()));
                }
            }
        }.execute();
    }
}
