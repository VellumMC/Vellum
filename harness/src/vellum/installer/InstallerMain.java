package vellum.installer;

import java.awt.GraphicsEnvironment;

public final class InstallerMain {
    private InstallerMain() {
    }

    public static void main(String[] args) {
        if (Cli.wants(args)) {
            System.exit(Cli.run(args, System.out, System.err));
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("No display is available. Use the command line mode, for example:");
            System.err.println("  java -jar vellum-installer.jar --cli server --dir <folder>");
            System.err.println(Cli.usage());
            System.exit(1);
            return;
        }
        InstallerWindow.open();
    }
}
