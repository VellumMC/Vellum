import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import vellum.auto.AutoConfig;

public class AutoConfigSetTest {
    public static void main(String[] args) {
        MixinTestSupport.run("a setting is changed in place and the rest of the file stays", () -> {
            Path dir = Files.createTempDirectory("autoconfig");
            Path file = dir.resolve("config/vellum.properties");
            AutoConfig.set(file, "autoinstall.client.enabled", "true");
            MixinTestSupport.check("created", AutoConfig.load(file).clientEnabled());
            Files.write(file, List.of("# my notes", "autoinstall.client.enabled=true", "autoinstall.server.name=Mine", "autoinstall.client.consent = ask"));
            AutoConfig.set(file, "autoinstall.client.enabled", "false");
            AutoConfig.set(file, "autoinstall.client.consent", "always");
            AutoConfig.set(file, "autoinstall.server.port", "30000");
            MixinTestSupport.eq("lines", List.of("# my notes", "autoinstall.client.enabled=false", "autoinstall.server.name=Mine",
                    "autoinstall.client.consent=always", "autoinstall.server.port=30000"), Files.readAllLines(file));
            AutoConfig c = AutoConfig.load(file);
            MixinTestSupport.check("read back", !c.clientEnabled() && c.clientConsent().equals("always") && c.serverPort() == 30000 && c.serverName().equals("Mine"));
            return null;
        });
        MixinTestSupport.run("a true or false option falls back when missing or odd", () -> {
            Path file = Files.createTempDirectory("autoconfig").resolve("v.properties");
            MixinTestSupport.check("missing file uses the default", AutoConfig.flag(file, "ui.ask-reload", true) && !AutoConfig.flag(file, "ui.ask-reload", false));
            AutoConfig.set(file, "ui.ask-reload", "false");
            MixinTestSupport.check("false is read", !AutoConfig.flag(file, "ui.ask-reload", true));
            AutoConfig.set(file, "ui.ask-reload", "maybe");
            MixinTestSupport.check("odd text uses the default", AutoConfig.flag(file, "ui.ask-reload", true));
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
