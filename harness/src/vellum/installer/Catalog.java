package vellum.installer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class Catalog {
    private final Pick bundled;
    private final Meta meta;

    public Catalog(Pick bundled, Meta meta) {
        this.bundled = bundled;
        this.meta = meta;
    }

    public static Catalog load(Hosts hosts, Bundled embedded, boolean offline, String userAgent, Consumer<String> warn)
            throws IOException {
        Meta meta = null;
        if (!offline) {
            try {
                meta = Meta.fetch(hosts, Meta.base(), userAgent);
            } catch (IOException | IllegalArgumentException e) {
                if (embedded == null) {
                    throw new IOException("Could not read the version list: " + e.getMessage(), e);
                }
                warn.accept("Could not read the version list (" + e.getMessage() + "), using the bundled version only.");
            }
        } else if (embedded == null) {
            throw new IOException("This installer has no bundled version, so --offline cannot be used.");
        }
        Pick pick = null;
        if (embedded != null) {
            pick = embedded.pick(meta == null ? null : meta.find(embedded.version()));
        }
        return new Catalog(pick, meta);
    }

    public List<Pick> picks(boolean prereleases) {
        List<Pick> out = new ArrayList<>();
        if (bundled != null) {
            out.add(bundled);
        }
        if (meta != null) {
            for (Meta.Entry e : meta.list(prereleases)) {
                if (bundled == null || !bundled.version().equals(e.version())) {
                    out.add(fromEntry(e));
                }
            }
        }
        return out;
    }

    public static Pick fromEntry(Meta.Entry e) {
        return new Pick(e.version(), e.type(), e.minecraft(), JarSource.remote(e.client()), JarSource.remote(e.server()), false, e.releaseTime());
    }

    public Pick preferred(boolean prereleases) {
        if (bundled != null) {
            return bundled;
        }
        Meta.Entry e = meta == null ? null : meta.preferred(prereleases);
        return e == null ? null : fromEntry(e);
    }

    public Pick find(String version) {
        if (bundled != null && bundled.version().equals(version)) {
            return bundled;
        }
        Meta.Entry e = meta == null ? null : meta.find(version);
        return e == null ? null : fromEntry(e);
    }

    public boolean empty() {
        return bundled == null && (meta == null || meta.all().isEmpty());
    }
}
