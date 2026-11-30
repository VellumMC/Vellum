package vellum.installer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;

final class InstallerWindow {
    private final Hosts hosts = Hosts.fromEnvironment();
    private Catalog catalog;

    private final JFrame frame = new JFrame("Vellum Installer");
    private final JComboBox<Pick> versions = new JComboBox<>();
    private final JComboBox<String> minecraft = new JComboBox<>();
    private final JCheckBox prereleases = new JCheckBox("Show prereleases");
    private final JTabbedPane tabs = new JTabbedPane();
    private final JRadioButton official = new JRadioButton("Official Minecraft launcher", true);
    private final JRadioButton prism = new JRadioButton("Prism Launcher (export files)");
    private final JTextField clientDir = new JTextField(DefaultDirs.minecraft().toString(), 28);
    private final JTextField serverDir = new JTextField(28);
    private final JCheckBox eula = new JCheckBox("I have read and agree to the Minecraft EULA");
    private final JCheckBox download = new JCheckBox("Download the Minecraft server (server.jar) from Mojang if it is missing");
    private final JButton install = new JButton("Install");
    private final JProgressBar bar = new JProgressBar(0, 1000);
    private final JTextArea log = new JTextArea(10, 60);
    private boolean updating;

    static void open() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new InstallerWindow().build());
    }

    private static GridBagConstraints cell(int x, int y, int w) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        c.gridwidth = w;
        c.anchor = GridBagConstraints.WEST;
        c.fill = x == 1 || w > 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
        c.weightx = x == 1 || w > 1 ? 1 : 0;
        c.insets = new Insets(3, 4, 3, 4);
        return c;
    }

    private void build() {
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        java.net.URL logo = InstallerWindow.class.getResource("/logo.png");
        if (logo != null) {
            ImageIcon icon = new ImageIcon(logo);
            head.add(new JLabel(new ImageIcon(icon.getImage().getScaledInstance(48, 48, java.awt.Image.SCALE_SMOOTH))));
            frame.setIconImage(icon.getImage());
        }
        JLabel title = new JLabel("Vellum Installer");
        title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD, 20f));
        head.add(title);

        JPanel pick = new JPanel(new GridBagLayout());
        pick.add(new JLabel("Vellum version"), cell(0, 0, 1));
        pick.add(versions, cell(1, 0, 1));
        pick.add(prereleases, cell(2, 0, 1));
        pick.add(new JLabel("Minecraft version"), cell(0, 1, 1));
        pick.add(minecraft, cell(1, 1, 1));

        ButtonGroup group = new ButtonGroup();
        group.add(official);
        group.add(prism);
        JPanel client = new JPanel(new GridBagLayout());
        client.add(official, cell(0, 0, 3));
        client.add(prism, cell(0, 1, 3));
        JLabel clientLabel = new JLabel("Game folder");
        client.add(clientLabel, cell(0, 2, 1));
        client.add(clientDir, cell(1, 2, 1));
        client.add(browse(clientDir), cell(2, 2, 1));
        official.addActionListener(e -> {
            clientLabel.setText("Game folder");
            clientDir.setText(DefaultDirs.minecraft().toString());
        });
        prism.addActionListener(e -> {
            clientLabel.setText("Output folder");
            clientDir.setText(Path.of(System.getProperty("user.home", "."), "vellum-prism").toString());
        });

        JPanel server = new JPanel(new GridBagLayout());
        server.add(new JLabel("Server folder"), cell(0, 0, 1));
        server.add(serverDir, cell(1, 0, 1));
        server.add(browse(serverDir), cell(2, 0, 1));
        JPanel eulaRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        eulaRow.add(eula);
        JButton link = new JButton("<html><u>" + ServerInstall.EULA_URL + "</u></html>");
        link.setBorderPainted(false);
        link.setContentAreaFilled(false);
        link.addActionListener(e -> browseTo(ServerInstall.EULA_URL));
        eulaRow.add(link);
        server.add(eulaRow, cell(0, 1, 3));
        server.add(download, cell(0, 2, 3));
        download.setEnabled(false);
        eula.addActionListener(e -> {
            download.setEnabled(eula.isSelected());
            if (!eula.isSelected()) {
                download.setSelected(false);
            }
        });
        tabs.addTab("Client", client);
        tabs.addTab("Server", server);

        log.setEditable(false);
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        JScrollPane scroll = new JScrollPane(log);
        scroll.setPreferredSize(new Dimension(560, 170));
        bar.setStringPainted(true);
        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        bottom.add(install, BorderLayout.WEST);
        bottom.add(bar, BorderLayout.CENTER);

        JPanel center = new JPanel(new BorderLayout(6, 6));
        center.add(pick, BorderLayout.NORTH);
        center.add(tabs, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout(6, 6));
        south.add(bottom, BorderLayout.NORTH);
        south.add(scroll, BorderLayout.CENTER);
        root.add(head, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        versions.addActionListener(e -> {
            if (!updating) {
                fillMinecraft();
            }
        });
        prereleases.addActionListener(e -> fillVersions());
        install.addActionListener(e -> start());
        install.setEnabled(false);
        append("Reading the version list...");
        loadCatalog();
    }

    private JButton browse(JTextField field) {
        JButton b = new JButton("Browse...");
        b.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(field.getText().isBlank() ? null : new java.io.File(field.getText()));
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                field.setText(fc.getSelectedFile().getAbsolutePath());
            }
        });
        return b;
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
            private final StringBuilder notes = new StringBuilder();

            @Override
            protected Catalog doInBackground() throws Exception {
                return Catalog.load(hosts, Bundled.fromResources(), false, Cli.AGENT, m -> notes.append(m).append('\n'));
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
        Pick want = keep != null ? find(picks, keep.version()) : catalog.preferred(prereleases.isSelected());
        if (want != null) {
            versions.setSelectedItem(want);
        }
        updating = false;
        fillMinecraft();
    }

    private static Pick find(List<Pick> picks, String version) {
        for (Pick p : picks) {
            if (p.version().equals(version)) {
                return p;
            }
        }
        return null;
    }

    private void fillMinecraft() {
        minecraft.removeAllItems();
        Pick p = (Pick) versions.getSelectedItem();
        if (p != null) {
            for (String m : p.minecraft()) {
                minecraft.addItem(m);
            }
        }
    }

    private void start() {
        Pick pick = (Pick) versions.getSelectedItem();
        String mc = (String) minecraft.getSelectedItem();
        if (pick == null || mc == null) {
            return;
        }
        boolean server = tabs.getSelectedIndex() == 1;
        boolean toPrism = !server && prism.isSelected();
        String dirText = (server ? serverDir : clientDir).getText().strip();
        if (dirText.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "Choose a folder first.", "Vellum Installer", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Path dir = Path.of(dirText);
        boolean accept = eula.isSelected();
        boolean fetchServer = server && accept && download.isSelected() && !ServerInstall.hasOfficialJar(dir);
        install.setEnabled(false);
        bar.setValue(0);
        append("Installing Vellum " + pick.version() + " for Minecraft " + mc + "...");
        new SwingWorker<Report, Object[]>() {
            @Override
            protected Report doInBackground() throws Exception {
                Progress progress = (m, f) -> publish(new Object[]{m, f});
                if (server) {
                    return ServerInstall.install(hosts, Cli.AGENT, pick, mc, dir, fetchServer, accept, progress);
                }
                return toPrism ? PrismExport.export(hosts, Cli.AGENT, pick, mc, dir, progress)
                        : OfficialInstall.install(hosts, Cli.AGENT, pick, mc, dir, progress);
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
                    JOptionPane.showMessageDialog(frame, "Installed.\n\n" + r.text(), "Vellum Installer", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    Throwable t = e.getCause() == null ? e : e.getCause();
                    bar.setString("Failed");
                    append("Error: " + t.getMessage());
                    JOptionPane.showMessageDialog(frame, "The install failed.\n\n" + t.getMessage(), "Vellum Installer",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
