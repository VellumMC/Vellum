import vellum.auto.WindowTitle;

public class WindowTitleTest {
    public static void main(String[] args) {
        MixinTestSupport.eq("menu", "Vellum (26.3)", WindowTitle.of("Minecraft 26.3"));
        MixinTestSupport.eq("modded mark is dropped", "Vellum (26.3)", WindowTitle.of("Minecraft* 26.3"));
        MixinTestSupport.eq("where the player is stays", "Vellum (26.3) - Multiplayer (LAN)", WindowTitle.of("Minecraft* 26.3 - Multiplayer (LAN)"));
        MixinTestSupport.eq("versions with spaces", "Vellum (26.4 Pre-Release 2) - Singleplayer",
                WindowTitle.of("Minecraft 26.4 Pre-Release 2 - Singleplayer"));
        MixinTestSupport.eq("other titles are left alone", "Something else", WindowTitle.of("Something else"));
        System.exit(MixinTestSupport.finish());
    }
}
