package org.spongepowered.asm.service;

import java.io.IOException;
import java.io.InputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.logging.SystemLogger;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;

public final class MixinService {
    private static final IClassBytecodeProvider PROVIDER = new IClassBytecodeProvider() {
        @Override
        public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException {
            return getClassNode(name, true, 0);
        }

        @Override
        public ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException {
            return getClassNode(name, runTransformers, 0);
        }

        @Override
        public ClassNode getClassNode(String name, boolean runTransformers, int readerFlags) throws ClassNotFoundException, IOException {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            try (InputStream in = loader.getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) {
                    throw new ClassNotFoundException(name);
                }
                ClassNode node = new ClassNode();
                new ClassReader(in.readAllBytes()).accept(node, readerFlags);
                return node;
            }
        }
    };

    private static final IMixinService SERVICE = new IMixinService() {
        @Override
        public String getName() {
            return "Vellum";
        }

        @Override
        public IClassBytecodeProvider getBytecodeProvider() {
            return PROVIDER;
        }

        @Override
        public boolean isValid() {
            return true;
        }

        @Override
        public String getSideName() {
            return MixinEnvironment.detectSide().name();
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            return Thread.currentThread().getContextClassLoader().getResourceAsStream(name);
        }

        @Override
        public ILogger getLogger(String name) {
            return new SystemLogger(name);
        }
    };

    private static final GlobalProperties PROPERTIES = new GlobalProperties();

    private MixinService() {
    }

    public static IMixinService getService() {
        return SERVICE;
    }

    public static IGlobalPropertyService getGlobalPropertyService() {
        return PROPERTIES;
    }

    public static void boot() {
    }

    public static void reset() {
        PROPERTIES.clear();
        Mixins.reset();
    }
}
