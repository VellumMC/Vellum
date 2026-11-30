package org.spongepowered.asm.mixin.injection.selectors;

import java.util.Map;
import java.util.TreeMap;

public final class TargetSelector {
    private static final Map<String, String> dynamicSelectors = new TreeMap<>();

    private TargetSelector() {
    }

    public static void register(Class<? extends ITargetSelectorDynamic> selectorClass, String namespace) {
        if (selectorClass == null || namespace == null || namespace.isEmpty()) {
            throw new IllegalArgumentException("A dynamic selector needs a class and a namespace");
        }
        String key = namespace.toLowerCase(java.util.Locale.ROOT);
        synchronized (dynamicSelectors) {
            String existing = dynamicSelectors.get(key);
            if (existing != null && !existing.equals(selectorClass.getName())) {
                throw new IllegalArgumentException("Selector namespace " + namespace + " is already registered by " + existing);
            }
            dynamicSelectors.put(key, selectorClass.getName());
        }
    }

    public static Map<String, String> getRegisteredNames() {
        synchronized (dynamicSelectors) {
            return new TreeMap<>(dynamicSelectors);
        }
    }

    public static void reset() {
        synchronized (dynamicSelectors) {
            dynamicSelectors.clear();
        }
    }
}
