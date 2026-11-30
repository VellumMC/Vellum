import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.util.Annotations;
import org.spongepowered.asm.util.asm.IAnnotationHandle;

public class MixinApiTest {
    enum Mode {
        ALPHA,
        BETA
    }

    @interface Defaults {
        int count() default 5;

        String label() default "none";
    }

    @Deprecated(since = "9", forRemoval = true)
    static class Annotated {
        @Deprecated
        int field;

        @Deprecated(since = "3")
        void method(@SuppressWarnings("x") int a, @Deprecated int b) {
        }
    }

    static ClassNode read(Class<?> type) throws Exception {
        try (InputStream in = type.getClassLoader().getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
            ClassNode node = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(node, 0);
            return node;
        }
    }

    static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    public static void main(String[] args) {
        MixinTestSupport.run("read real class annotations", () -> {
            ClassNode node = read(Annotated.class);
            AnnotationNode onClass = Annotations.getVisible(node, Deprecated.class);
            MixinTestSupport.check("class annotation found", onClass != null);
            MixinTestSupport.eq("string value", "9", Annotations.getValue(onClass, "since"));
            MixinTestSupport.eq("boolean value", true, Annotations.getValue(onClass, "forRemoval"));
            MixinTestSupport.check("missing key is null", Annotations.getValue(onClass, "absent") == null);
            MixinTestSupport.check("invisible absent", Annotations.getInvisible(node, Deprecated.class) == null);
            FieldNode field = node.fields.stream().filter(f -> f.name.equals("field")).findFirst().orElseThrow();
            MixinTestSupport.check("field annotation", Annotations.getVisible(field, Deprecated.class) != null);
            MixinTestSupport.check("field other annotation", Annotations.getVisible(field, Final.class) == null);
            MethodNode m = method(node, "method");
            MixinTestSupport.eq("method value", "3", Annotations.getValue(Annotations.getVisible(m, Deprecated.class), "since"));
            MixinTestSupport.eq("simple name", "Deprecated", Annotations.getSimpleName(onClass));
            MixinTestSupport.eq("simple name of class", "Deprecated", Annotations.getSimpleName(Deprecated.class));
            MixinTestSupport.eq("desc", "Ljava/lang/Deprecated;", Annotations.getDesc(Deprecated.class));
            return null;
        });

        MixinTestSupport.run("parameter annotations", () -> {
            MethodNode m = method(read(Annotated.class), "method");
            MixinTestSupport.check("parameter 1 deprecated", Annotations.getVisibleParameter(m, Deprecated.class, 1) != null);
            MixinTestSupport.check("parameter 0 not deprecated", Annotations.getVisibleParameter(m, Deprecated.class, 0) == null);
            MixinTestSupport.check("out of range", Annotations.getVisibleParameter(m, Deprecated.class, 7) == null);
            MixinTestSupport.check("negative", Annotations.getVisibleParameter(m, Deprecated.class, -1) == null);
            MixinTestSupport.check("no parameter annotations", Annotations.getInvisibleParameter(new MethodNode(), Deprecated.class, 0) == null);
            return null;
        });

        MixinTestSupport.run("value defaults", () -> {
            AnnotationNode node = new AnnotationNode("LMixinApiTest$Defaults;");
            node.values = new ArrayList<>(List.of("label", "x"));
            MixinTestSupport.eq("explicit", "x", Annotations.getValue(node, "label", "fallback"));
            MixinTestSupport.eq("fallback", "fallback", Annotations.getValue(node, "other", "fallback"));
            MixinTestSupport.eq("declared default", 5, Annotations.<Integer>getValue(node, "count", Defaults.class));
            MixinTestSupport.eq("declared default not needed", "x", Annotations.<String>getValue(node, "label", Defaults.class));
            MixinTestSupport.check("no such member", Annotations.getValue(node, "nothing", Defaults.class) == null);
            MixinTestSupport.check("null annotation", Annotations.getValue(null, "label") == null);
            MixinTestSupport.check("no values", Annotations.getValue(new AnnotationNode("LA;"), "label") == null);
            return null;
        });

        MixinTestSupport.run("enum and list values", () -> {
            AnnotationNode node = new AnnotationNode("LA;");
            Annotations.setValue(node, "mode", Mode.BETA);
            MixinTestSupport.eq("enum packed", "LMixinApiTest$Mode;", ((String[]) Annotations.getValue(node, "mode"))[0]);
            MixinTestSupport.eq("enum value", Mode.BETA, Annotations.getValue(node, "mode", Mode.class, Mode.ALPHA));
            MixinTestSupport.eq("enum default", Mode.ALPHA, Annotations.getValue(node, "none", Mode.class, Mode.ALPHA));
            Annotations.setValue(node, "list", List.of("a", "b"));
            Annotations.setValue(node, "single", "one");
            MixinTestSupport.eq("list", List.of("a", "b"), Annotations.getValue(node, "list", true));
            MixinTestSupport.eq("single wrapped", List.of("one"), Annotations.getValue(node, "single", true));
            MixinTestSupport.eq("missing empty", List.of(), Annotations.getValue(node, "missing", true));
            Annotations.setValue(node, "modes", List.of(new String[]{"LMixinApiTest$Mode;", "ALPHA"}, new String[]{"LMixinApiTest$Mode;", "BETA"}));
            MixinTestSupport.eq("enum list", List.of(Mode.ALPHA, Mode.BETA), Annotations.getValue(node, "modes", true, Mode.class));
            boolean mismatch = false;
            try {
                Annotations.getValue(node, "mode", Thread.State.class, Thread.State.NEW);
            } catch (IllegalArgumentException ex) {
                mismatch = true;
            }
            MixinTestSupport.check("enum class mismatch rejected", mismatch);
            return null;
        });

        MixinTestSupport.run("setValue", () -> {
            AnnotationNode node = new AnnotationNode("LA;");
            Annotations.setValue(node, "a", 1);
            Annotations.setValue(node, "b", 2);
            Annotations.setValue(node, "a", 3);
            MixinTestSupport.eq("replaced in place", List.of("a", 3, "b", 2), node.values);
            return null;
        });

        MixinTestSupport.run("setVisible and setInvisible", () -> {
            MethodNode m = new MethodNode();
            Annotations.setVisible(m, Inject.class, "method", "tick", "cancellable", true);
            AnnotationNode got = Annotations.getVisible(m, Inject.class);
            MixinTestSupport.eq("pairs", "tick", Annotations.getValue(got, "method"));
            MixinTestSupport.eq("pairs boolean", true, Annotations.getValue(got, "cancellable"));
            Annotations.setVisible(m, Inject.class, "method", "other");
            MixinTestSupport.eq("replaced annotation", 1, m.visibleAnnotations.size());
            MixinTestSupport.eq("replaced value", "other", Annotations.getValue(Annotations.getVisible(m, Inject.class), "method"));
            Annotations.setInvisible(m, Final.class);
            MixinTestSupport.check("invisible", Annotations.getInvisible(m, Final.class) != null);
            MixinTestSupport.check("visible separate", Annotations.getVisible(m, Final.class) == null);
            FieldNode f = new FieldNode(Opcodes.ASM9, 0, "f", "I", null, null);
            Annotations.setVisible(f, Final.class);
            Annotations.setInvisible(f, Overwrite.class);
            MixinTestSupport.check("field visible", Annotations.getVisible(f, Final.class) != null);
            MixinTestSupport.check("field invisible", Annotations.getInvisible(f, Overwrite.class) != null);
            boolean rejected = false;
            try {
                Annotations.setVisible(m, Inject.class, 5, "x");
            } catch (IllegalArgumentException ex) {
                rejected = true;
            }
            MixinTestSupport.check("non string key rejected", rejected);
            return null;
        });

        MixinTestSupport.run("single annotation", () -> {
            MethodNode m = new MethodNode();
            MixinTestSupport.check("none", Annotations.getSingleVisible(m, Inject.class, Overwrite.class) == null);
            Annotations.setVisible(m, Overwrite.class);
            MixinTestSupport.check("one", Annotations.getSingleVisible(m, Inject.class, Overwrite.class) != null);
            Annotations.setVisible(m, Inject.class);
            boolean conflict = false;
            try {
                Annotations.getSingleVisible(m, Inject.class, Overwrite.class);
            } catch (IllegalArgumentException ex) {
                conflict = ex.getMessage().contains("@Inject") && ex.getMessage().contains("@Overwrite");
            }
            MixinTestSupport.check("conflict names both", conflict);
            Annotations.setInvisible(m, Final.class);
            MixinTestSupport.check("invisible single", Annotations.getSingleInvisible(m, Final.class, Overwrite.class) != null);
            return null;
        });

        MixinTestSupport.run("merge", () -> {
            MethodNode from = new MethodNode();
            MethodNode to = new MethodNode();
            Annotations.setVisible(from, Overwrite.class, "constraints", "A");
            Annotations.setVisible(from, Inject.class);
            Annotations.setVisible(to, Overwrite.class, "constraints", "B");
            Annotations.merge(from, to);
            MixinTestSupport.eq("mergeable replaced", "A", Annotations.getValue(Annotations.getVisible(to, Overwrite.class), "constraints"));
            MixinTestSupport.check("injector not merged", Annotations.getVisible(to, Inject.class) == null);
            ClassNode cf = new ClassNode();
            ClassNode ct = new ClassNode();
            cf.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/Final;")));
            Annotations.merge(cf, ct);
            MixinTestSupport.check("class merge creates list", Annotations.getVisible(ct, Final.class) != null);
            return null;
        });

        MixinTestSupport.run("handles", () -> {
            AnnotationNode node = new AnnotationNode("LA;");
            Annotations.setValue(node, "value", "v");
            Annotations.setValue(node, "flag", true);
            Annotations.setValue(node, "type", org.objectweb.asm.Type.getType("LB;"));
            Annotations.setValue(node, "types", List.of(org.objectweb.asm.Type.getType("LC;"), org.objectweb.asm.Type.getType("LD;")));
            AnnotationNode inner = new AnnotationNode("LI;");
            Annotations.setValue(inner, "value", 7);
            Annotations.setValue(node, "inner", inner);
            Annotations.setValue(node, "inners", List.of(inner, inner));
            IAnnotationHandle h = Annotations.handleOf(node);
            MixinTestSupport.check("exists", h.exists());
            MixinTestSupport.eq("desc", "LA;", h.getDesc());
            MixinTestSupport.eq("value", "v", h.getValue());
            MixinTestSupport.eq("default", "d", h.getValue("none", "d"));
            MixinTestSupport.eq("boolean", true, h.getBoolean("flag", false));
            MixinTestSupport.eq("boolean default", false, h.getBoolean("nothing", false));
            MixinTestSupport.eq("type", "LB;", h.getTypeValue("type").getDescriptor());
            MixinTestSupport.eq("types", 2, h.getTypeList("types").size());
            MixinTestSupport.eq("inner value", 7, h.getAnnotation("inner").getValue());
            MixinTestSupport.eq("inner list", 2, h.getAnnotationList("inners").size());
            MixinTestSupport.eq("single as list", List.of("v"), h.getList());
            MixinTestSupport.check("same handle", Annotations.handleOf(h) == h);
            MixinTestSupport.check("null handle does not exist", !Annotations.handleOf(null).exists());
            MixinTestSupport.check("missing nested annotation", !h.getAnnotation("none").exists());
            return null;
        });

        System.exit(MixinTestSupport.finish());
    }
}
