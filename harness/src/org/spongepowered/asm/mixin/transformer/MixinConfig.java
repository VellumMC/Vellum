package org.spongepowered.asm.mixin.transformer;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class MixinConfig {
    private static final Set<String> globalMixinList = Collections.synchronizedSet(new HashSet<>());

    private MixinConfig() {
    }

    static boolean isListed(String fqMixinName) {
        return globalMixinList.contains(fqMixinName);
    }

    static boolean claim(String fqMixinName) {
        return globalMixinList.add(fqMixinName);
    }

    static void reset() {
        globalMixinList.clear();
    }
}
