package org.spongepowered.asm.mixin.injection.selectors;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public abstract class ElementNode<TNode> {
    public enum NodeType {
        METHOD,
        FIELD,
        INSN
    }

    public boolean isField() {
        return getType() == NodeType.FIELD;
    }

    public abstract NodeType getType();

    public MethodNode getMethod() {
        return null;
    }

    public FieldNode getField() {
        return null;
    }

    public AbstractInsnNode getInsn() {
        return null;
    }

    public abstract String getOwner();

    public String getImplOwner() {
        return getOwner();
    }

    public abstract String getName();

    public String getImplName() {
        return getName();
    }

    public abstract String getDesc();

    public String getImplDesc() {
        return getDesc();
    }

    public abstract String getSignature();

    public abstract TNode get();

    @Override
    public String toString() {
        return getName() + (isField() ? ":" : "") + getDesc();
    }

    @Override
    public final boolean equals(Object obj) {
        return obj instanceof ElementNode<?> other && Objects.equals(get(), other.get());
    }

    @Override
    public final int hashCode() {
        return Objects.hashCode(get());
    }

    private static final class Method extends ElementNode<MethodNode> {
        private final String owner;
        private final MethodNode node;

        Method(ClassNode owner, MethodNode node) {
            this.owner = owner != null ? owner.name : null;
            this.node = node;
        }

        @Override
        public NodeType getType() {
            return NodeType.METHOD;
        }

        @Override
        public MethodNode getMethod() {
            return node;
        }

        @Override
        public String getOwner() {
            return owner;
        }

        @Override
        public String getName() {
            return node.name;
        }

        @Override
        public String getDesc() {
            return node.desc;
        }

        @Override
        public String getSignature() {
            return node.signature;
        }

        @Override
        public MethodNode get() {
            return node;
        }
    }

    private static final class Field extends ElementNode<FieldNode> {
        private final String owner;
        private final FieldNode node;

        Field(ClassNode owner, FieldNode node) {
            this.owner = owner != null ? owner.name : null;
            this.node = node;
        }

        @Override
        public NodeType getType() {
            return NodeType.FIELD;
        }

        @Override
        public FieldNode getField() {
            return node;
        }

        @Override
        public String getOwner() {
            return owner;
        }

        @Override
        public String getName() {
            return node.name;
        }

        @Override
        public String getDesc() {
            return node.desc;
        }

        @Override
        public String getSignature() {
            return node.signature;
        }

        @Override
        public FieldNode get() {
            return node;
        }
    }

    private static final class Insn<TInsn extends AbstractInsnNode> extends ElementNode<TInsn> {
        private final TInsn node;

        Insn(TInsn node) {
            this.node = node;
        }

        @Override
        public NodeType getType() {
            return NodeType.INSN;
        }

        @Override
        public AbstractInsnNode getInsn() {
            return node;
        }

        @Override
        public String getOwner() {
            return node instanceof MethodInsnNode m ? m.owner : node instanceof FieldInsnNode f ? f.owner : null;
        }

        @Override
        public String getName() {
            return node instanceof MethodInsnNode m ? m.name : node instanceof FieldInsnNode f ? f.name : null;
        }

        @Override
        public String getDesc() {
            return node instanceof MethodInsnNode m ? m.desc : node instanceof FieldInsnNode f ? f.desc : null;
        }

        @Override
        public String getSignature() {
            return null;
        }

        @Override
        public TInsn get() {
            return node;
        }
    }

    public static ElementNode<MethodNode> of(ClassNode owner, MethodNode method) {
        return new Method(owner, method);
    }

    public static ElementNode<FieldNode> of(ClassNode owner, FieldNode field) {
        return new Field(owner, field);
    }

    @SuppressWarnings("unchecked")
    public static <TNode> ElementNode<TNode> of(ClassNode owner, TNode node) {
        if (node instanceof MethodNode m) {
            return (ElementNode<TNode>) new Method(owner, m);
        }
        if (node instanceof FieldNode f) {
            return (ElementNode<TNode>) new Field(owner, f);
        }
        throw new IllegalArgumentException("Cannot create an element node for " + node);
    }

    public static <TNode extends AbstractInsnNode> ElementNode<TNode> of(TNode insn) {
        return new Insn<>(insn);
    }

    public static <TNode> List<ElementNode<TNode>> listOf(ClassNode owner, List<TNode> nodes) {
        List<ElementNode<TNode>> out = new ArrayList<>();
        for (TNode node : nodes) {
            out.add(of(owner, node));
        }
        return out;
    }

    public static List<ElementNode<FieldNode>> fieldList(ClassNode classNode) {
        return listOf(classNode, classNode.fields);
    }

    public static List<ElementNode<MethodNode>> methodList(ClassNode classNode) {
        return listOf(classNode, classNode.methods);
    }

    public static Iterable<ElementNode<AbstractInsnNode>> insnList(InsnList insns) {
        List<ElementNode<AbstractInsnNode>> out = new ArrayList<>();
        for (AbstractInsnNode insn : insns) {
            out.add(new Insn<>(insn));
        }
        return out;
    }
}
