package vellum.installer;

import java.awt.GraphicsEnvironment;
import vellum.installer.ui.InstallerFrame;
import vellum.installer.ui.Render;

public final class InstallerMain {
    private InstallerMain() {
    }

    public static void main(String[] args) {
        if (Render.wants(args)) {
            System.exit(Render.run(args, System.out, System.err));
            return;
        }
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
        InstallerFrame.open();
    }
}
