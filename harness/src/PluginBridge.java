import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

final class PluginBridge {
    private PluginBridge() {
    }

    private record View(MixinSpec.MixinInfo m) implements IMixinInfo {
        @Override
        public org.spongepowered.asm.mixin.extensibility.IMixinConfig getConfig() {
            return m.config;
        }

        @Override
        public String getName() {
            return m.name;
        }

        @Override
        public String getClassName() {
            return m.name;
        }

        @Override
        public String getClassRef() {
            return MixinSpec.className(m.desc);
        }

        @Override
        public byte[] getClassBytes() {
            return m.bytes;
        }

        @Override
        public boolean isDetachedSuper() {
            return false;
        }

        @Override
        public ClassNode getClassNode(int flags) {
            ClassNode node = new ClassNode();
            new ClassReader(m.bytes).accept(node, flags);
            return node;
        }

        @Override
        public List<String> getTargetClasses() {
            return m.targets.stream().map(t -> t.replace('/', '.')).toList();
        }

        @Override
        public int getPriority() {
            return m.priority;
        }
    }

    static IMixinInfo view(MixinSpec.MixinInfo m) {
        return new View(m);
    }

    static byte[] run(byte[] bytes, List<MixinSpec.MixinInfo> mixins, boolean post) {
        if (mixins.stream().noneMatch(m -> m.plugin != null)) {
            return bytes;
        }
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String target = node.name.replace('/', '.');
        for (MixinSpec.MixinInfo m : mixins) {
            if (m.plugin == null) {
                continue;
            }
            if (post) {
                m.plugin.postApply(target, node, m.name, new View(m));
            } else {
                m.plugin.preApply(target, node, m.name, new View(m));
            }
        }
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(w);
        return w.toByteArray();
    }
}
