package org.spongepowered.asm.mixin.transformer;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;

public final class ConfigData implements IMixinConfig {
    private final String name;
    private final MixinEnvironment env;
    private final IMixinConfigSource source;
    private final String mixinPackage;
    private final int priority;
    private final boolean required;
    private final IMixinConfigPlugin plugin;
    private final Set<String> targets;
    private final Map<String, Object> decorations = new HashMap<>();

    public ConfigData(String name, MixinEnvironment env, IMixinConfigSource source, String mixinPackage, int priority,
                      boolean required, IMixinConfigPlugin plugin, Set<String> targets) {
        this.name = name;
        this.env = env;
        this.source = source;
        this.mixinPackage = mixinPackage;
        this.priority = priority;
        this.required = required;
        this.plugin = plugin;
        this.targets = targets;
    }

    @Override
    public MixinEnvironment getEnvironment() {
        return env;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public IMixinConfigSource getSource() {
        return source;
    }

    @Override
    public String getCleanSourceId() {
        return source != null ? source.getId() : null;
    }

    @Override
    public String getMixinPackage() {
        return mixinPackage;
    }

    @Override
    public int getPriority() {
        return priority;
    }

    @Override
    public IMixinConfigPlugin getPlugin() {
        return plugin;
    }

    @Override
    public boolean isRequired() {
        return required;
    }

    @Override
    public Set<String> getTargets() {
        return targets;
    }

    @Override
    public synchronized <V> void decorate(String key, V value) {
        if (decorations.containsKey(key)) {
            throw new IllegalArgumentException(String.format("Decoration with key '%s' already exists on config %s", key, name));
        }
        decorations.put(key, value);
    }

    @Override
    public synchronized boolean hasDecoration(String key) {
        return decorations.containsKey(key);
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized <V> V getDecoration(String key) {
        return (V) decorations.get(key);
    }

    @Override
    public String toString() {
        return name;
    }
}
