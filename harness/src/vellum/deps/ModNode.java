package vellum.deps;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.fabricmc.loader.vellum.ModMetadataImpl;
import net.fabricmc.loader.vellum.VersionParser;
import net.fabricmc.loader.vellum.VersionPredicateImpl;

public final class ModNode {
    public record Req(String id, List<VersionPredicate> ranges) {
        public static Req of(String id, String... ranges) {
            List<VersionPredicate> out = new ArrayList<>();
            try {
                for (String r : ranges) {
                    out.add(VersionPredicateImpl.parse(r));
                }
            } catch (VersionParsingException e) {
                throw new IllegalArgumentException("Invalid version range for " + id + ": " + e.getMessage(), e);
            }
            if (out.isEmpty()) {
                out.add(VersionPredicateImpl.ANY);
            }
            return new Req(id, List.copyOf(out));
        }

        public boolean matches(Version version) {
            for (VersionPredicate p : ranges) {
                if (p.test(version)) {
                    return true;
                }
            }
            return false;
        }

        public String describe() {
            StringBuilder sb = new StringBuilder();
            for (VersionPredicate p : ranges) {
                if (sb.length() > 0) {
                    sb.append(" or ");
                }
                sb.append(p);
            }
            return sb.toString();
        }
    }

    public final String id;
    public final Version version;
    public final String label;
    public final String parent;
    public final boolean builtin;
    public boolean lenient;
    public String environment = "*";
    public final List<String> provides = new ArrayList<>();
    public final List<Req> depends = new ArrayList<>();
    public final List<Req> recommends = new ArrayList<>();
    public final List<Req> suggests = new ArrayList<>();
    public final List<Req> breaks = new ArrayList<>();
    public final List<Req> conflicts = new ArrayList<>();

    public ModNode(String id, String version, String label, String parent, boolean builtin) {
        this.id = id;
        try {
            this.version = VersionParser.parse(version, false);
        } catch (VersionParsingException e) {
            throw new IllegalArgumentException("Invalid version " + version + " for " + id + ": " + e.getMessage(), e);
        }
        this.label = label;
        this.parent = parent;
        this.builtin = builtin;
    }

    public static ModNode of(String id, String version) {
        return new ModNode(id, version, id + ".jar", null, false);
    }

    public static ModNode builtin(String id, String version) {
        return new ModNode(id, version, null, null, true);
    }

    public ModNode lenient() {
        lenient = true;
        return this;
    }

    public static ModNode from(ModMetadataImpl meta, String label, String parent) {
        ModNode n = new ModNode(meta.getId(), meta.getVersion().getFriendlyString(), label, parent, false);
        n.environment = meta.getEnvironment() == ModEnvironment.CLIENT ? "client"
                : meta.getEnvironment() == ModEnvironment.SERVER ? "server" : "*";
        n.provides.addAll(meta.getProvides());
        for (ModDependency d : meta.getDependencies()) {
            Req r = new Req(d.getModId(), List.copyOf(d.getVersionRequirements()));
            switch (d.getKind()) {
                case DEPENDS -> n.depends.add(r);
                case RECOMMENDS -> n.recommends.add(r);
                case SUGGESTS -> n.suggests.add(r);
                case BREAKS -> n.breaks.add(r);
                default -> n.conflicts.add(r);
            }
        }
        return n;
    }

    public ModNode environment(String e) {
        environment = e;
        return this;
    }

    public ModNode provides(String... ids) {
        provides.addAll(List.of(ids));
        return this;
    }

    public ModNode depends(String id, String... ranges) {
        depends.add(Req.of(id, ranges));
        return this;
    }

    public ModNode recommends(String id, String... ranges) {
        recommends.add(Req.of(id, ranges));
        return this;
    }

    public ModNode suggests(String id, String... ranges) {
        suggests.add(Req.of(id, ranges));
        return this;
    }

    public ModNode breaks(String id, String... ranges) {
        breaks.add(Req.of(id, ranges));
        return this;
    }

    public ModNode conflicts(String id, String... ranges) {
        conflicts.add(Req.of(id, ranges));
        return this;
    }

    public ModNode jar(String name) {
        return new ModNode(id, version.getFriendlyString(), name, parent, builtin).copyFrom(this);
    }

    private ModNode copyFrom(ModNode o) {
        environment = o.environment;
        provides.addAll(o.provides);
        depends.addAll(o.depends);
        recommends.addAll(o.recommends);
        suggests.addAll(o.suggests);
        breaks.addAll(o.breaks);
        conflicts.addAll(o.conflicts);
        return this;
    }

    public ModNode nestedIn(String parentId, String path) {
        return new ModNode(id, version.getFriendlyString(), path, parentId, builtin).copyFrom(this);
    }

    public boolean nested() {
        return parent != null;
    }

    public String describe() {
        String v = id + " " + version.getFriendlyString();
        return label == null ? v : v + " (" + label + ")";
    }

    @Override
    public String toString() {
        return describe();
    }
}
