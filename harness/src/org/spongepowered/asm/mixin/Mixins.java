package org.spongepowered.asm.mixin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;
import org.spongepowered.asm.mixin.injection.selectors.TargetSelector;
import org.spongepowered.asm.mixin.transformer.Config;

public final class Mixins {
    private static final Set<String> errorHandlers = new LinkedHashSet<>();
    private static final Set<String> registeredConfigs = new LinkedHashSet<>();

    private Mixins() {
    }

    public static void addConfigurations(String... configNames) {
        for (String configName : configNames) {
            addConfiguration(configName);
        }
    }

    public static void addConfigurations(String[] configNames, IMixinConfigSource source) {
        for (String configName : configNames) {
            addConfiguration(configName, source);
        }
    }

    public static void addConfiguration(String configFile) {
        addConfiguration(configFile, (IMixinConfigSource) null);
    }

    public static void addConfiguration(String configFile, IMixinConfigSource source) {
        synchronized (registeredConfigs) {
            if (registeredConfigs.add(configFile)) {
                Config.create(configFile, MixinEnvironment.getDefaultEnvironment(), source);
            }
        }
    }

    public static int getUnvisitedCount() {
        return getConfigNames().size();
    }

    public static Set<Config> getConfigs() {
        Set<Config> out = new LinkedHashSet<>();
        for (String name : getConfigNames()) {
            out.add(Config.create(name, MixinEnvironment.getDefaultEnvironment()));
        }
        return out;
    }

    public static List<String> getConfigNames() {
        synchronized (registeredConfigs) {
            return new ArrayList<>(registeredConfigs);
        }
    }

    public static void registerErrorHandlerClass(String handlerName) {
        if (handlerName != null) {
            synchronized (errorHandlers) {
                errorHandlers.add(handlerName);
            }
        }
    }

    public static Set<String> getErrorHandlerClasses() {
        synchronized (errorHandlers) {
            return Collections.unmodifiableSet(new LinkedHashSet<>(errorHandlers));
        }
    }

    public static void reset() {
        synchronized (errorHandlers) {
            errorHandlers.clear();
        }
        synchronized (registeredConfigs) {
            registeredConfigs.clear();
        }
        Config.reset();
        TargetSelector.reset();
    }
}
