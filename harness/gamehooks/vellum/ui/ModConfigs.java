package vellum.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

final class ModConfigs {
    private ModConfigs() {
    }

    static Map<String, ConfigScreenFactory<?>> found;

    static synchronized ConfigScreenFactory<?> of(String id) {
        if (found == null) {
            found = new HashMap<>();
            Map<String, ConfigScreenFactory<?>> own = new HashMap<>();
            try {
                for (EntrypointContainer<ModMenuApi> c : FabricLoader.getInstance().getEntrypointContainers("modmenu", ModMenuApi.class)) {
                    String mod = c.getProvider().getMetadata().getId();
                    try {
                        ModMenuApi api = c.getEntrypoint();
                        ConfigScreenFactory<?> factory = api.getModConfigScreenFactory();
                        if (factory != null) {
                            own.put(mod, factory);
                        }
                        found.putAll(api.getProvidedConfigScreenFactories());
                    } catch (Throwable t) {
                        System.err.println("  settings screen of " + mod + " unavailable: " + t);
                    }
                }
            } catch (Throwable t) {
                System.err.println("  settings screens unavailable: " + t);
            }
            found.putAll(own);
        }
        return found.get(id);
    }
}
