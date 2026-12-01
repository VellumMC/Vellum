package vellum.auto;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;

public final class ModList {
    private ModList() {
    }

    static final Set<String> BUILT_IN = Set.of("minecraft", "java", "fabricloader");

    /** Returns the mods a player installed, by name: no built-ins, libraries, children of another mod or bundled mods. */
    public static List<ModContainer> installed(Collection<ModContainer> all) {
        return all.stream()
                .filter(m -> !BUILT_IN.contains(m.getMetadata().getId()) && m.getContainingMod().isEmpty() && !hidden(m))
                .sorted(Comparator.comparing((ModContainer m) -> m.getMetadata().getName().toLowerCase(Locale.ROOT))
                        .thenComparing(m -> m.getMetadata().getId()))
                .toList();
    }

    /** Mod Menu's own rule: a "library" badge, or a parent mod the entry belongs under. */
    static boolean hidden(ModContainer m) {
        CustomValue menu = m.getMetadata().getCustomValue("modmenu");
        if (menu == null || menu.getType() != CustomValue.CvType.OBJECT) {
            return false;
        }
        CustomValue badges = menu.getAsObject().get("badges");
        if (badges != null && badges.getType() == CustomValue.CvType.ARRAY) {
            for (CustomValue b : badges.getAsArray()) {
                if (b.getType() == CustomValue.CvType.STRING && b.getAsString().equals("library")) {
                    return true;
                }
            }
        }
        return menu.getAsObject().get("parent") != null;
    }
}
