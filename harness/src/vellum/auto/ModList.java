package vellum.auto;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.loader.api.ModContainer;

public final class ModList {
    private ModList() {
    }

    static final Set<String> BUILT_IN = Set.of("minecraft", "java", "fabricloader");

    /** Returns the mods a player installed, by name: no built-ins and nothing that came inside another mod. */
    public static List<ModContainer> installed(Collection<ModContainer> all) {
        return all.stream()
                .filter(m -> !BUILT_IN.contains(m.getMetadata().getId()) && m.getContainingMod().isEmpty())
                .sorted(Comparator.comparing((ModContainer m) -> m.getMetadata().getName().toLowerCase(Locale.ROOT))
                        .thenComparing(m -> m.getMetadata().getId()))
                .toList();
    }
}
