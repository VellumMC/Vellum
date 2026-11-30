import java.util.ArrayList;
import java.util.List;
import vellum.deps.ModNode;
import vellum.deps.Problem;
import vellum.deps.Resolution;
import vellum.deps.Resolver;

public class DependencyTest {
    static final List<ModNode> BUILTIN = List.of(ModNode.builtin("minecraft", "26.3"), ModNode.builtin("java", "25.0.1"),
            ModNode.builtin("fabricloader", "0.19.5"));

    static ModNode mod(String id, String version) {
        return ModNode.of(id, version);
    }

    static Resolution run(String side, ModNode... mods) {
        return Resolver.resolve(List.of(mods), side, BUILTIN);
    }

    static List<String> ids(Resolution r) {
        List<String> out = new ArrayList<>();
        for (ModNode n : r.order()) {
            out.add(n.id);
        }
        return out;
    }

    public static void main(String[] args) {
        MixinTestSupport.run("order", () -> {
            Resolution r = run("client", mod("app", "1.0").depends("lib", ">=1.0"), mod("lib", "1.2").depends("core", "*"),
                    mod("core", "3.0"), mod("zeta", "1.0"), mod("alpha", "1.0"));
            MixinTestSupport.check("clean graph has no problems", r.ok());
            MixinTestSupport.eq("dependencies first, ties by id", List.of("alpha", "core", "lib", "app", "zeta"), ids(r));
            MixinTestSupport.eq("order is stable across input order", ids(r), ids(run("client", mod("alpha", "1.0"),
                    mod("zeta", "1.0"), mod("core", "3.0"), mod("lib", "1.2").depends("core", "*"),
                    mod("app", "1.0").depends("lib", ">=1.0"))));
            return null;
        });
        MixinTestSupport.run("builtins", () -> {
            Resolution r = run("client", mod("a", "1.0").depends("minecraft", ">=26.1").depends("java", ">=21")
                    .depends("fabricloader", ">=0.15.0"));
            MixinTestSupport.check("built in ids satisfy depends", r.ok());
            MixinTestSupport.eq("built in ids are not in the order", List.of("a"), ids(r));
            Resolution old = run("client", mod("a", "1.0").jar("a.jar").depends("minecraft", "~1.21"));
            MixinTestSupport.eq("minecraft version mismatch names the found version",
                    "a 1.0 (a.jar) needs minecraft ~1.21, but found 26.3 (built in)", old.problems().get(0).text());
            return null;
        });
        MixinTestSupport.run("prerelease bounds", () -> {
            Resolution r = run("client", mod("a", "1.0").depends("minecraft", ">=26.3-", "~26.3-").depends("b", ">=0.30.2- <0.31.0-")
                    .breaks("b", "<0.30.2-"), mod("b", "0.30.2"));
            MixinTestSupport.check("a trailing dash bound includes the release", r.ok());
            MixinTestSupport.check("a release is below the next minor with a dash", !run("client",
                    mod("a", "1.0").depends("b", "<0.30.2-"), mod("b", "0.30.2")).ok());
            return null;
        });
        MixinTestSupport.run("lenient built in", () -> {
            List<ModNode> loader = List.of(ModNode.builtin("fabricloader", "0.19.5").lenient());
            Resolution r = Resolver.resolve(List.of(mod("a", "1.0").jar("a.jar").depends("fabricloader", ">=0.20.1")),
                    "client", loader);
            MixinTestSupport.check("a newer loader requirement is only a warning", r.ok());
            MixinTestSupport.eq("warning text", "a 1.0 (a.jar) needs fabricloader >=0.20.1, but found 0.19.5 (built in)",
                    r.warnings().get(0));
            return null;
        });
        MixinTestSupport.run("missing", () -> {
            Resolution r = run("client", mod("fastquit", "1.2.0").jar("fastquit.jar").depends("cloth-config", ">=15.0.0")
                    .depends("fabric-resource-loader-v0", "*"));
            MixinTestSupport.check("missing dependencies fail", !r.ok());
            MixinTestSupport.eq("two problems", 2, r.problems().size());
            MixinTestSupport.eq("exact message format",
                    "fastquit 1.2.0 (fastquit.jar) needs cloth-config >=15.0.0, but it is not installed",
                    r.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.MISSING, r.problems().get(0).kind());
            MixinTestSupport.eq("full message",
                    "Mod loading failed, 2 problems found:\n"
                            + "  - fastquit 1.2.0 (fastquit.jar) needs cloth-config >=15.0.0, but it is not installed\n"
                            + "  - fastquit 1.2.0 (fastquit.jar) needs fabric-resource-loader-v0 *, but it is not installed",
                    r.message());
            MixinTestSupport.eq("failed mod is not in the order", List.of(), ids(r));
            return null;
        });
        MixinTestSupport.run("version", () -> {
            Resolution r = run("client", mod("fastquit", "1.2.0").jar("fastquit.jar").depends("cloth-config", ">=15.0.0"),
                    mod("cloth-config", "14.1.0").jar("cloth-config.jar"));
            MixinTestSupport.eq("wrong version shows the found one",
                    "fastquit 1.2.0 (fastquit.jar) needs cloth-config >=15.0.0, but found 14.1.0 (cloth-config.jar)",
                    r.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.VERSION, r.problems().get(0).kind());
            MixinTestSupport.eq("cloth stays loadable", List.of("cloth-config"), ids(r));
            Resolution any = run("client", mod("a", "1").depends("b", "*"), mod("b", "0.0.1-beta"));
            MixinTestSupport.check("star matches anything", any.ok());
            Resolution multi = run("client", mod("a", "1").depends("b", ">=2.0", "1.x"), mod("b", "1.4"));
            MixinTestSupport.check("any of several ranges matches", multi.ok());
            Resolution wild = run("client", mod("a", "1").depends("b", "1.2.x"), mod("b", "1.3.0"));
            MixinTestSupport.check("wildcard range mismatch fails", !wild.ok());
            return null;
        });
        MixinTestSupport.run("provides", () -> {
            Resolution r = run("client", mod("user", "1.0").depends("fabric", ">=0.100"),
                    mod("fabric-api", "0.165.2").provides("fabric"));
            MixinTestSupport.check("provides alias satisfies a dependency", r.ok());
            MixinTestSupport.eq("provider loads first", List.of("fabric-api", "user"), ids(r));
            Resolution bad = run("client", mod("user", "1.0").jar("user.jar").depends("fabric", ">=1.0"),
                    mod("fabric-api", "0.165.2").jar("fabric-api.jar").provides("fabric"));
            MixinTestSupport.eq("alias version mismatch names the provider",
                    "user 1.0 (user.jar) needs fabric >=1.0, but found 0.165.2 (provided by fabric-api, fabric-api.jar)",
                    bad.problems().get(0).text());
            return null;
        });
        MixinTestSupport.run("breaks", () -> {
            Resolution r = run("client", mod("a", "1.0").jar("a.jar").breaks("b", "<2.0"), mod("b", "1.5").jar("b.jar"),
                    mod("c", "1.0").depends("a", "*"));
            MixinTestSupport.eq("breaks message", "a 1.0 (a.jar) breaks b <2.0, but b 1.5 (b.jar) is installed",
                    r.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.BREAKS, r.problems().get(0).kind());
            MixinTestSupport.eq("dependents of the broken mod are also affected", 2, r.problems().size());
            MixinTestSupport.check("cascade is flagged", r.problems().get(1).cascade());
            MixinTestSupport.eq("only the survivor remains", List.of("b"), ids(r));
            MixinTestSupport.check("breaks outside the range is fine", run("client", mod("a", "1.0").breaks("b", "<2.0"),
                    mod("b", "2.1")).ok());
            MixinTestSupport.check("breaks of an absent mod is fine", run("client", mod("a", "1.0").breaks("b")).ok());
            Resolution viaAlias = run("client", mod("a", "1.0").breaks("old"), mod("b", "1.0").provides("old"));
            MixinTestSupport.check("breaks matches provides aliases", !viaAlias.ok());
            Resolution c = run("client", mod("a", "1.0").jar("a.jar").conflicts("b", "*"), mod("b", "1.5").jar("b.jar"));
            MixinTestSupport.eq("conflicts message", "a 1.0 (a.jar) conflicts with b *, but b 1.5 (b.jar) is installed",
                    c.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.CONFLICTS, c.problems().get(0).kind());
            return null;
        });
        MixinTestSupport.run("soft", () -> {
            Resolution r = run("client", mod("a", "1.0").jar("a.jar").recommends("x", ">=2").suggests("y"), mod("x", "1.0"));
            MixinTestSupport.check("recommends and suggests never fail", r.ok());
            MixinTestSupport.eq("two warnings", 2, r.warnings().size());
            MixinTestSupport.eq("recommends warning", "a 1.0 (a.jar) recommends x >=2, but found 1.0 (x.jar)",
                    r.warnings().get(0));
            MixinTestSupport.eq("suggests warning", "a 1.0 (a.jar) suggests y *, but it is not installed",
                    r.warnings().get(1));
            MixinTestSupport.eq("mod still loads", List.of("a", "x"), ids(r));
            return null;
        });
        MixinTestSupport.run("environment", () -> {
            ModNode gui = mod("gui", "1.0").jar("gui.jar").environment("client");
            Resolution server = run("server", gui, mod("core", "1.0"));
            MixinTestSupport.check("client only mod is skipped on a server", server.ok());
            MixinTestSupport.eq("skipped list", List.of("gui"), server.skipped().stream().map(n -> n.id).toList());
            MixinTestSupport.eq("order has the rest", List.of("core"), ids(server));
            MixinTestSupport.eq("client keeps it", List.of("core", "gui"), ids(run("client", gui, mod("core", "1.0"))));
            Resolution dep = run("server", gui, mod("user", "1.0").jar("user.jar").depends("gui", "*"));
            MixinTestSupport.eq("dependency on a skipped mod explains why",
                    "user 1.0 (user.jar) needs gui *, but it is not installed (gui 1.0 (gui.jar) is client only and was "
                            + "skipped on the server)", dep.problems().get(0).text());
            MixinTestSupport.check("server only mod skipped on client", ids(run("client", mod("s", "1").environment("server")))
                    .isEmpty());
            MixinTestSupport.check("a skipped mod's own problems are ignored", run("server",
                    mod("gui", "1.0").environment("client").depends("missing")).ok());
            return null;
        });
        MixinTestSupport.run("duplicates", () -> {
            Resolution r = run("client", mod("a", "1.0").jar("a1.jar"), mod("a", "1.1").jar("a2.jar"));
            MixinTestSupport.eq("duplicate message names both jars",
                    "Mod id a is provided twice: a 1.0 (a1.jar) and a 1.1 (a2.jar)", r.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.DUPLICATE, r.problems().get(0).kind());
            MixinTestSupport.eq("first one stays in the order", List.of("a"), ids(r));
            Resolution builtin = run("client", mod("minecraft", "1.0").jar("fake.jar"));
            MixinTestSupport.check("a mod cannot reuse a built in id", !builtin.ok());
            ModNode top = mod("lib", "1.0").jar("top.jar");
            ModNode inner = mod("lib", "2.0").nestedIn("host", "host.jar!/META-INF/jars/lib.jar");
            Resolution nest = run("client", mod("host", "1.0"), inner, top);
            MixinTestSupport.check("nested duplicate yields to the top level mod", nest.ok());
            MixinTestSupport.eq("top level jar wins", "top.jar", nest.order().stream().filter(n -> n.id.equals("lib"))
                    .findFirst().get().label);
            Resolution two = run("client", mod("lib", "1.0").nestedIn("p", "p.jar!/a.jar"),
                    mod("lib", "1.3").nestedIn("q", "q.jar!/a.jar"), mod("lib", "1.1").nestedIn("r", "r.jar!/a.jar"));
            MixinTestSupport.check("nested duplicates are not an error", two.ok());
            MixinTestSupport.eq("highest nested version wins", "1.3", two.order().get(0).version.getFriendlyString());
            return null;
        });
        MixinTestSupport.run("cycle", () -> {
            Resolution r = run("client", mod("a", "1").jar("a.jar").depends("b"), mod("b", "1").jar("b.jar").depends("c"),
                    mod("c", "1").jar("c.jar").depends("a"), mod("d", "1").jar("d.jar").depends("a"),
                    mod("ok", "1"));
            MixinTestSupport.eq("cycle message",
                    "Dependency cycle: a -> b -> c -> a (a 1 (a.jar), b 1 (b.jar), c 1 (c.jar))",
                    r.problems().get(0).text());
            MixinTestSupport.eq("kind", Problem.Kind.CYCLE, r.problems().get(0).kind());
            MixinTestSupport.eq("a dependent of the cycle is reported as affected", 2, r.problems().size());
            MixinTestSupport.check("dependent flagged", r.problems().get(1).cascade()
                    && r.problems().get(1).text().startsWith("d 1 (d.jar)"));
            MixinTestSupport.eq("unrelated mods still load", List.of("ok"), ids(r));
            Resolution self = run("client", mod("s", "1").depends("s"));
            MixinTestSupport.check("self dependency is a cycle", self.problems().get(0).text().startsWith(
                    "Dependency cycle: s -> s"));
            return null;
        });
        MixinTestSupport.run("combined", () -> {
            Resolution r = run("client", mod("a", "1.0").jar("a.jar").depends("x", ">=2"), mod("b", "1.0").jar("b.jar")
                    .depends("y").breaks("a"), mod("c", "1.0").depends("b"));
            MixinTestSupport.eq("all problems grouped in one message",
                    "Mod loading failed, 3 problems found:\n"
                            + "  - a 1.0 (a.jar) needs x >=2, but it is not installed\n"
                            + "  - b 1.0 (b.jar) needs y *, but it is not installed\n"
                            + "  - b 1.0 (b.jar) breaks a *, but a 1.0 (a.jar) is installed\n"
                            + "These mods are also affected:\n"
                            + "  - c 1.0 (c.jar) needs b *, but b is not loaded because it has problems of its own",
                    r.message());
            MixinTestSupport.eq("dropped", 3, r.dropped().size());
            MixinTestSupport.eq("ok message is empty", "", run("client", mod("a", "1")).message());
            return null;
        });
        MixinTestSupport.run("large", () -> {
            List<ModNode> mods = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                ModNode n = mod(String.format("mod%03d", 199 - i), "1." + i).jar("m" + i + ".jar");
                if (i < 199) {
                    n.depends(String.format("mod%03d", 198 - i), ">=1.0");
                }
                if (i % 7 == 0) {
                    n.recommends("absent");
                }
                mods.add(n);
            }
            long t0 = System.nanoTime();
            Resolution r = Resolver.resolve(mods, "client", BUILTIN);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            MixinTestSupport.check("large chain resolves with no problems", r.ok());
            MixinTestSupport.eq("all loaded", 200, r.order().size());
            MixinTestSupport.eq("chain is ordered from the root", "mod000", r.order().get(0).id);
            MixinTestSupport.eq("chain ends with the leaf", "mod199", r.order().get(199).id);
            MixinTestSupport.check("200 mods resolve fast (" + ms + " ms)", ms < 1000);
            List<ModNode> ring = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                ring.add(mod("r" + i, "1").depends("r" + ((i + 1) % 200)));
            }
            Resolution cyc = Resolver.resolve(ring, "client", BUILTIN);
            MixinTestSupport.eq("200 mod ring is one cycle problem", 1, cyc.problems().size());
            return null;
        });
        System.exit(MixinTestSupport.finish());
    }
}
