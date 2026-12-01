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

    static final Set<String> LIBRARY_IDS = Set.of("fabric-api", "fabric-loader", "fabric-language-kotlin", "fabric-language-scala", "mixinextras",
            "mixinsquared", "modmenu", "cloth-config", "cloth-config2", "yet_another_config_lib_v3", "owo", "midnightlib", "geckolib", "architectury",
            "forgeconfigapiport", "kotlinx-coroutines-core", "org_jetbrains_kotlin_kotlin-stdlib");
    static final java.util.regex.Pattern LIBRARY_NAME = java.util.regex.Pattern.compile("(?i).*\\b(api|lib|library|libs|stdlib)\\b.*|.*-lib\\b.*");

    /** The mods a player installed, by name, without the game, the loader, libraries, children of another mod or bundled mods. */
    public static List<ModContainer> installed(Collection<ModContainer> all) {
        return sorted(all.stream().filter(m -> real(m) && !library(m)));
    }

    /** The libraries among them: what mods ship for other mods to use. */
    public static List<ModContainer> libraries(Collection<ModContainer> all) {
        return sorted(all.stream().filter(m -> real(m) && library(m)));
    }

    static boolean real(ModContainer m) {
        return !BUILT_IN.contains(m.getMetadata().getId()) && m.getContainingMod().isEmpty() && !"builtin".equals(m.getMetadata().getType());
    }

    static List<ModContainer> sorted(java.util.stream.Stream<ModContainer> s) {
        return s.sorted(Comparator.comparing((ModContainer m) -> m.getMetadata().getName().toLowerCase(Locale.ROOT))
                .thenComparing(m -> m.getMetadata().getId())).toList();
    }

    static final java.util.regex.Pattern MAVEN_ID = java.util.regex.Pattern.compile("(org|io|com|net|de|dev|me|ch|fr|uk|eu|xyz|gg)_[a-z0-9_.\\-]+");

    static boolean library(ModContainer m) {
        String id = m.getMetadata().getId();
        return hidden(m) || generated(m) || LIBRARY_IDS.contains(id) || id.startsWith("fabric-") || MAVEN_ID.matcher(id).matches()
                || LIBRARY_NAME.matcher(m.getMetadata().getName()).matches();
    }

    /** A plain library jar that Loom wrapped as a mod: its id is the maven group and artifact joined with underscores. */
    static boolean generated(ModContainer m) {
        return m.getMetadata().containsCustomValue("fabric-loom:generated");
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
