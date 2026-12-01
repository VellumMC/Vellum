package com.terraformersmc.modmenu.api;

import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vellum.ui.ModsScreen;

/** The Mod Menu entrypoint mods use to offer a settings screen; Vellum's own mod list calls it. */
public interface ModMenuApi {
    static Screen createModsScreen(Screen previous) {
        return new ModsScreen(previous);
    }

    static Component createModsButtonText() {
        return Component.literal("Mods");
    }

    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> null;
    }

    default UpdateChecker getUpdateChecker() {
        return null;
    }

    default Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
        return Map.of();
    }

    default Map<String, UpdateChecker> getProvidedUpdateCheckers() {
        return Map.of();
    }

    default void attachModpackBadges(Consumer<String> consumer) {
    }
}
