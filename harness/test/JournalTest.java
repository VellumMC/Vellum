import vellum.link.Journal;

public class JournalTest {
    public static void main(String[] args) throws Exception {
        Journal j = new Journal();
        j.record(Journal.Kind.REGISTRY, "alpha", "ResourceKey[block / alpha:one]");
        j.record(Journal.Kind.REGISTRY, "alpha", "ResourceKey[block / alpha:two]");
        j.record(Journal.Kind.EVENT, "alpha", "net.demo.Tick");
        j.record(Journal.Kind.EVENT, "beta", "net.demo.Tick");
        j.record(Journal.Kind.EVENT, "beta", "net.demo.Join");
        j.record(Journal.Kind.KEYBIND, "gamma", "key.gamma.open");

        MixinTestSupport.eq("registry count", 2L, j.count("alpha", Journal.Kind.REGISTRY));
        MixinTestSupport.eq("event count", 2L, j.count("beta", Journal.Kind.EVENT));
        MixinTestSupport.eq("missing owner", 0L, j.count("delta", Journal.Kind.EVENT));
        MixinTestSupport.eq("entries of an owner", 3, j.entriesOf("alpha").size());
        MixinTestSupport.eq("registry owner must reboot", "reboot", j.plan("alpha").action());
        MixinTestSupport.check("reason names the registry entries", j.plan("alpha").reasons().get(0).startsWith("2 registry entries"));
        MixinTestSupport.eq("events only can stay live", "live", j.plan("beta").action());
        MixinTestSupport.eq("keybind owner must reboot", "reboot", j.plan("gamma").action());
        MixinTestSupport.eq("unknown mod is live", "live", j.plan("nobody").action());
        MixinTestSupport.eq("describe", "2 registry entries, 1 event listeners, 0 keybinds", j.describe("alpha"));
        String s = j.summary(10);
        MixinTestSupport.check("summary lists owners by size", s.indexOf("alpha") < s.indexOf("gamma") && s.startsWith("journal: 6 entries"));
        MixinTestSupport.eq("per owner rows", 3, j.byOwner().size());
        java.nio.file.Path file = java.nio.file.Files.createTempFile("journal", ".tsv");
        j.write(file);
        MixinTestSupport.eq("file has one line per entry", 6, java.nio.file.Files.readAllLines(file).size());
        System.exit(MixinTestSupport.finish());
    }
}
