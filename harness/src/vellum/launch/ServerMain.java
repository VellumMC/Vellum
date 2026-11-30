package vellum.launch;

import java.nio.file.Path;
import java.util.List;

public final class ServerMain {
    private ServerMain() {
    }

    public static void main(String[] args) throws Exception {
        Path cwd = Path.of("").toAbsolutePath();
        LaunchArgs.ServerArgs sa = LaunchArgs.server(args, System.getProperty("vellum.server.jar"), cwd);
        ServerLayout.Layout layout = ServerLayout.extract(sa.serverJar(), cwd.resolve(".vellum/server"));
        Isolate.run(ServerMain.class, "BootLoop", "run", new Class<?>[]{int.class, boolean.class, Path.class, List.class, String[].class},
                1, true, layout.gameJar(), layout.libraries(), sa.gameArgs());
    }
}
