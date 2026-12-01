import java.lang.classfile.AccessFlags;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.FieldModel;
import java.lang.classfile.FieldTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class AccessWidener {
    private static final int PUBLIC = 0x1;
    private static final int PRIVATE = 0x2;
    private static final int PROTECTED = 0x4;
    private static final int FINAL = 0x10;

    private record Member(boolean field, String name, String desc, String action) {
    }

    private final Map<String, String> classes = new HashMap<>();
    private final Map<String, List<Member>> members = new HashMap<>();

    boolean isEmpty() {
        return classes.isEmpty() && members.isEmpty();
    }

    void addClass(String owner, String action) {
        classes.put(owner, action);
    }

    void addMember(String owner, boolean field, String name, String desc, String action) {
        members.computeIfAbsent(owner, k -> new ArrayList<>()).add(new Member(field, name, desc, action));
    }

    void parse(String text) {
        String[] lines = text.split("\\R");
        if (lines.length == 0) {
            return;
        }
        String[] head = lines[0].trim().split("\\s+");
        if (head.length < 3 || !(head[0].equals("accessWidener") || head[0].equals("classTweaker")) || !head[2].equals("named")
                && !head[2].equals("official")) {
            return;
        }
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int hash = line.indexOf('#');
            if (hash >= 0) {
                line = line.substring(0, hash);
            }
            String[] p = line.trim().split("\\s+");
            if (p.length < 3) {
                continue;
            }
            String action = p[0].startsWith("transitive-") ? p[0].substring(11) : p[0];
            switch (p[1]) {
                case "class" -> widenOwner(p[2], action);
                case "field", "method" -> {
                    if (p.length >= 5) {
                        members.computeIfAbsent(p[2], k -> new ArrayList<>()).add(new Member(p[1].equals("field"), p[3], p[4], action));
                        // As in Fabric, opening up a member also opens its class, or other loaders still could not reach it.
                        if (!action.equals("mutable")) {
                            widenOwner(p[2], action);
                        }
                    }
                }
                default -> {
                }
            }
        }
    }

    private void widenOwner(String owner, String action) {
        classes.merge(owner, action, (a, b) -> a.equals("extendable") || b.equals("extendable") ? "extendable" : a);
    }

    static byte[] publicInner(byte[] bytes) {
        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(bytes);
        String self = model.thisClass().asInternalName();
        return cf.transformClass(model, (cb, ce) -> {
            if (ce instanceof AccessFlags af) {
                cb.withFlags((af.flagsMask() & ~(PRIVATE | PROTECTED)) | PUBLIC);
            } else if (ce instanceof InnerClassesAttribute ica) {
                List<InnerClassInfo> out = new ArrayList<>();
                for (InnerClassInfo info : ica.classes()) {
                    out.add(info.innerClass().asInternalName().equals(self)
                            ? InnerClassInfo.of(info.innerClass(), info.outerClass(), info.innerName(), (info.flagsMask() & ~(PRIVATE | PROTECTED)) | PUBLIC)
                            : info);
                }
                cb.with(InnerClassesAttribute.of(out));
            } else if (ce instanceof MethodModel m && m.methodName().equalsString("<init>")) {
                cb.transformMethod(m, (mb, me) -> {
                    if (me instanceof AccessFlags af) {
                        mb.withFlags((af.flagsMask() & ~(PRIVATE | PROTECTED)) | PUBLIC);
                    } else {
                        mb.with(me);
                    }
                });
            } else {
                cb.with(ce);
            }
        });
    }

    byte[] apply(byte[] bytes, String internalName) {
        if (!classes.containsKey(internalName) && !members.containsKey(internalName)) {
            return bytes;
        }
        ClassFile cf = ClassFile.of();
        ClassModel model = cf.parse(bytes);
        String classAction = classes.get(internalName);
        List<Member> mine = members.getOrDefault(internalName, List.of());
        ClassTransform t = (cb, ce) -> {
            if (ce instanceof AccessFlags af && classAction != null) {
                cb.withFlags(widenClass(af.flagsMask(), classAction));
            } else if (ce instanceof InnerClassesAttribute ica && classAction != null) {
                List<InnerClassInfo> out = new ArrayList<>();
                for (InnerClassInfo info : ica.classes()) {
                    if (info.innerClass().asInternalName().equals(internalName)) {
                        out.add(InnerClassInfo.of(info.innerClass(), info.outerClass(), info.innerName(),
                                widenClass(info.flagsMask(), classAction)));
                    } else {
                        out.add(info);
                    }
                }
                cb.with(InnerClassesAttribute.of(out));
            } else if (ce instanceof MethodModel m) {
                String action = actionFor(mine, false, m.methodName().stringValue(), m.methodType().stringValue());
                if (action == null) {
                    cb.with(ce);
                } else {
                    cb.transformMethod(m, (mb, me) -> {
                        if (me instanceof AccessFlags af) {
                            mb.withFlags(widenMember(af.flagsMask(), action));
                        } else {
                            mb.with(me);
                        }
                    });
                }
            } else if (ce instanceof FieldModel f) {
                String action = actionFor(mine, true, f.fieldName().stringValue(), f.fieldType().stringValue());
                if (action == null) {
                    cb.with(ce);
                } else {
                    cb.transformField(f, (fb, fe) -> {
                        if (fe instanceof AccessFlags af) {
                            fb.withFlags(widenMember(af.flagsMask(), action));
                        } else {
                            fb.with(fe);
                        }
                    });
                }
            } else {
                cb.with(ce);
            }
        };
        return cf.transformClass(model, t);
    }

    private static String actionFor(List<Member> mine, boolean field, String name, String desc) {
        String result = null;
        for (Member m : mine) {
            if (m.field() == field && m.name().equals(name) && m.desc().equals(desc)) {
                if (result == null || m.action().equals("extendable") || m.action().equals("mutable")) {
                    result = result == null ? m.action() : result + "+" + m.action();
                }
            }
        }
        return result;
    }

    private static int widenClass(int mask, String action) {
        int m = (mask & ~(PRIVATE | PROTECTED)) | PUBLIC;
        return action.equals("extendable") ? m & ~FINAL : m;
    }

    private static int widenMember(int mask, String action) {
        int m = mask;
        if (action.contains("accessible")) {
            m = (m & ~(PRIVATE | PROTECTED)) | PUBLIC;
        }
        if (action.contains("extendable")) {
            if ((m & PUBLIC) == 0) {
                m = (m & ~PRIVATE) | PROTECTED;
            }
            m &= ~FINAL;
        }
        if (action.contains("mutable")) {
            m &= ~FINAL;
        }
        return m;
    }
}
