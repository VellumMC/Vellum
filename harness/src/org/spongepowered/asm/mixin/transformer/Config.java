package org.spongepowered.asm.mixin.transformer;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;

public class Config {
    private static final Map<String, Config> allConfigs = new HashMap<>();

    private final String name;
    private final ConfigData config;

    private Config(String name, MixinEnvironment env, IMixinConfigSource source) {
        this.name = name;
        this.config = new ConfigData(name, env, source, null, IMixinConfig.DEFAULT_PRIORITY, true, null, Collections.emptySet());
    }

    public String getName() {
        return name;
    }

    public boolean isVisited() {
        return false;
    }

    public IMixinConfig getConfig() {
        return config;
    }

    public MixinEnvironment getEnvironment() {
        return config.getEnvironment();
    }

    public Config getParent() {
        return null;
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Config other && other.name.equals(name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    public static Config create(String configFile, MixinEnvironment outer) {
        return create(configFile, outer, null);
    }

    public static Config create(String configFile, IMixinConfigSource source) {
        return create(configFile, MixinEnvironment.getDefaultEnvironment(), source);
    }

    public static Config create(String configFile, MixinEnvironment outer, IMixinConfigSource source) {
        synchronized (allConfigs) {
            return allConfigs.computeIfAbsent(configFile, n -> new Config(n, outer, source));
        }
    }

    public static boolean isMixinListed(String fqMixinName) {
        return MixinConfig.isListed(fqMixinName);
    }

    public static boolean claimMixin(String fqMixinName) {
        return MixinConfig.claim(fqMixinName);
    }

    public static void reset() {
        synchronized (allConfigs) {
            allConfigs.clear();
        }
        MixinConfig.reset();
    }
}
