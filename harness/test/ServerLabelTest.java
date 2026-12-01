import java.nio.file.Files;
import java.nio.file.Path;
import vellum.auto.Brands;
import vellum.auto.ServerLabel;

public class ServerLabelTest {
    static void label(String versionName, String brand, String loader, String text) {
        ServerLabel l = ServerLabel.of(versionName, brand);
        MixinTestSupport.eq(versionName + " / " + brand, loader + ": " + text, l.loader() + ": " + l.text());
    }

    public static void main(String[] args) throws Exception {
        MixinTestSupport.run("labels", () -> {
            label("26.3", null, "vanilla", "vanilla (26.3)");
            label("26.4 Pre-Release 2", null, "vanilla", "vanilla (26.4 Pre-Release 2)");
            label("26w14a", null, "vanilla", "vanilla (26w14a)");
            label("Paper 26.3", null, "paper", "paper (26.3)");
            label("dabusiness 26.3", null, "other", "dabusiness (26.3)");
            label("§ddabusiness", null, "other", "dabusiness");
            label("", null, "other", "unknown");
            label("dabusiness 26.3", "Leaf", "leaf", "leaf (26.3)");
            label("26.3", "Purpur", "purpur", "purpur (26.3)");
            label("dabusiness", "vanilla", "vanilla", "vanilla (dabusiness)");
            label("26.3", "MyHost", "other", "MyHost (26.3)");
            label("Paper 26.3", "MyHost", "paper", "paper (26.3)");
            label("x".repeat(80), null, "other", "x".repeat(32));
            return null;
        });
        MixinTestSupport.run("brands", () -> {
            Path file = Files.createTempDirectory("brands").resolve("sub/brands.properties");
            Brands b = new Brands(file);
            MixinTestSupport.check("nothing known at first", b.get("a.example") == null && !Files.exists(file));
            b.put("A.example:25565 ", "Leaf");
            b.put(null, "Leaf");
            b.put("b.example", " ");
            MixinTestSupport.eq("a brand survives a restart", "Leaf", new Brands(file).get("a.example:25565"));
            MixinTestSupport.check("blank values are ignored", new Brands(file).get("b.example") == null);
            b.put("a.example:25565", "x".repeat(200));
            MixinTestSupport.eq("long brands are clipped", 64, new Brands(file).get("a.example:25565").length());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
