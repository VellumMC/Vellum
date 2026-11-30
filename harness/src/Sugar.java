import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Signature;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LocalVariable;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Sugar {
    private Sugar() {
    }

    static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    static final String SHARE = "Lcom/llamalad7/mixinextras/sugar/Share;";
    static final String CANCELLABLE = "Lcom/llamalad7/mixinextras/sugar/Cancellable;";
    static final String COERCE = "Lcom/llamalad7/mixinextras/sugar/Coerce;";
    static final String SHARE_PREFIX = "vellum$share$";

    private static final String REF_PACKAGE = "com.llamalad7.mixinextras.sugar.ref.";
    private static final Map<ClassDesc, ClassDesc> REFS = new HashMap<>();

    static {
        REFS.put(ref("LocalRef"), ConstantDescs.CD_Object);
        REFS.put(ref("LocalIntRef"), ConstantDescs.CD_int);
        REFS.put(ref("LocalLongRef"), ConstantDescs.CD_long);
        REFS.put(ref("LocalFloatRef"), ConstantDescs.CD_float);
        REFS.put(ref("LocalDoubleRef"), ConstantDescs.CD_double);
        REFS.put(ref("LocalBooleanRef"), ConstantDescs.CD_boolean);
        REFS.put(ref("LocalByteRef"), ConstantDescs.CD_byte);
        REFS.put(ref("LocalShortRef"), ConstantDescs.CD_short);
        REFS.put(ref("LocalCharRef"), ConstantDescs.CD_char);
    }

    private static ClassDesc ref(String simple) {
        return ClassDesc.of(REF_PACKAGE + simple);
    }

    private record Marks(Annotation local, Annotation share, Annotation cancellable, Annotation coerce) {
        boolean sugar() {
            return local != null || share != null || cancellable != null || coerce != null;
        }
    }

    private static List<Marks> marks(MethodModel m) {
        int n = m.methodTypeSymbol().parameterCount();
        Annotation[][] found = new Annotation[n][4];
        List<List<Annotation>> lists = new ArrayList<>();
        m.findAttribute(Attributes.runtimeInvisibleParameterAnnotations()).ifPresent(a -> lists.addAll(a.parameterAnnotations()));
        m.findAttribute(Attributes.runtimeVisibleParameterAnnotations()).ifPresent(a -> lists.addAll(a.parameterAnnotations()));
        for (int i = 0; i < lists.size(); i++) {
            if (i >= n) {
                break;
            }
            int idx = i;
            for (Annotation a : lists.get(i)) {
                if (a.className().equalsString(LOCAL)) {
                    found[idx][0] = a;
                } else if (a.className().equalsString(SHARE)) {
                    found[idx][1] = a;
                } else if (a.className().equalsString(CANCELLABLE)) {
                    found[idx][2] = a;
                } else if (a.className().equalsString(COERCE)) {
                    found[idx][3] = a;
                }
            }
        }
        List<Marks> out = new ArrayList<>();
        for (Annotation[] f : found) {
            out.add(new Marks(f[0], f[1], f[2], f[3]));
        }
        return out;
    }

    static int leading(MethodModel handler) {
        List<Marks> marks = marks(handler);
        for (int i = 0; i < marks.size(); i++) {
            if (marks.get(i).sugar()) {
                return i;
            }
        }
        return marks.size();
    }

    static boolean present(MethodModel handler) {
        return leading(handler) < handler.methodTypeSymbol().parameterCount();
    }

    static boolean isRef(ClassDesc type) {
        return REFS.containsKey(type);
    }

    static int prologueEnd(List<CodeElement> els) {
        Map<Label, Integer> labels = new HashMap<>();
        for (int i = 0; i < els.size(); i++) {
            if (els.get(i) instanceof LabelTarget lt) {
                labels.put(lt.label(), i);
            }
        }
        int end = 0;
        for (CodeElement e : els) {
            if (e instanceof LocalVariable v && v.name().stringValue().startsWith(SHARE_PREFIX)) {
                Integer at = labels.get(v.startScope());
                if (at != null) {
                    end = Math.max(end, at);
                }
            }
        }
        return end;
    }

    private static String encode(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (Character.isLetterOrDigit(c) && c < 128 || c == '_') {
                sb.append(c);
            } else {
                sb.append('$').append(String.format("%04x", (int) c));
            }
        }
        return sb.toString();
    }

    static Session session(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code) {
        return new Session(ctx, target, code);
    }

    private static final class Share {
        final String id;
        final ClassDesc iface;
        final boolean fresh;
        int slot;
        Label ready;

        Share(String id, ClassDesc iface, int slot, boolean fresh) {
            this.id = id;
            this.iface = iface;
            this.slot = slot;
            this.fresh = fresh;
        }

        ClassDesc impl() {
            return implOf(iface);
        }
    }

    private static ClassDesc implOf(ClassDesc iface) {
        return ClassDesc.of(iface.packageName() + "." + iface.displayName() + "Impl");
    }

    private enum Mode {
        VALUE, REF, SHARE, CANCEL
    }

    private static final class Arg {
        final Mode mode;
        final ClassDesc type;
        final LocalVars.Local local;
        final ClassDesc valueType;
        final Share share;
        int temp = -1;

        Arg(Mode mode, ClassDesc type, LocalVars.Local local, ClassDesc valueType, Share share) {
            this.mode = mode;
            this.type = type;
            this.local = local;
            this.valueType = valueType;
            this.share = share;
        }
    }

    static final class Plan {
        private final MixinSpec.TargetMethod target;
        private final List<Arg> args = new ArrayList<>();

        private Plan(MixinSpec.TargetMethod target) {
            this.target = target;
        }

        boolean isEmpty() {
            return args.isEmpty();
        }
    }

    static final class Session {
        private final WeaveContext ctx;
        private final MixinSpec.TargetMethod target;
        private final CodeModel code;
        private LocalVars lv;
        private Map<String, Share> shares;

        private Session(WeaveContext ctx, MixinSpec.TargetMethod target, CodeModel code) {
            this.ctx = ctx;
            this.target = target;
            this.code = code;
        }

        LocalVars locals() {
            if (lv == null) {
                lv = LocalVars.of(target, code);
            }
            return lv;
        }

        private Map<String, Share> shares() {
            if (shares == null) {
                shares = new LinkedHashMap<>();
                for (CodeElement e : code.elementList()) {
                    if (e instanceof LocalVariable v && v.name().stringValue().startsWith(SHARE_PREFIX)) {
                        String id = v.name().stringValue().substring(SHARE_PREFIX.length());
                        shares.put(id, new Share(id, v.typeSymbol(), v.slot(), false));
                    }
                }
            }
            return shares;
        }

        Plan plan(MixinSpec.Handler h, MethodModel handler, int pos) {
            Plan plan = new Plan(target);
            MethodTypeDesc type = handler.methodTypeSymbol();
            List<Marks> marks = marks(handler);
            int lead = leading(handler);
            for (int i = lead; i < type.parameterCount(); i++) {
                Marks mk = marks.get(i);
                ClassDesc pt = type.parameterType(i);
                String where = "sugar parameter " + i + " (" + pt.displayName() + ")";
                if (!mk.sugar()) {
                    throw ctx.error(h, where + " is followed by a parameter without @Local, @Share or @Cancellable;"
                            + " sugar parameters must be last");
                }
                int kinds = (mk.local != null ? 1 : 0) + (mk.share != null ? 1 : 0) + (mk.cancellable != null ? 1 : 0);
                if (kinds > 1) {
                    throw ctx.error(h, where + " has more than one of @Local, @Share and @Cancellable");
                }
                if (kinds == 0) {
                    throw ctx.error(h, where + " has @Coerce without @Local");
                }
                if (mk.local != null) {
                    plan.args.add(local(h, handler, i, pt, mk, pos, where));
                } else if (mk.share != null) {
                    plan.args.add(share(h, pt, mk, where));
                } else {
                    plan.args.add(cancel(h, pt, where));
                }
            }
            return plan;
        }

        private Arg cancel(MixinSpec.Handler h, ClassDesc pt, String where) {
            boolean returnsValue = !target.type().returnType().equals(ConstantDescs.CD_void);
            ClassDesc expected = returnsValue ? InjectKind.CIR : InjectKind.CI;
            if (!pt.equals(expected)) {
                throw ctx.error(h, where + " must be " + expected.displayName() + " because the target "
                        + (returnsValue ? "returns a value" : "returns void"));
            }
            return new Arg(Mode.CANCEL, pt, null, null, null);
        }

        private Arg share(MixinSpec.Handler h, ClassDesc pt, Marks mk, String where) {
            if (!isRef(pt)) {
                throw ctx.error(h, where + " with @Share must be one of the LocalRef types");
            }
            String key = MixinSpec.string(MixinSpec.element(mk.share, "value"), "");
            if (key.isEmpty()) {
                throw ctx.error(h, where + " has an empty @Share key");
            }
            String ns = MixinSpec.string(MixinSpec.element(mk.share, "namespace"), "");
            String id = encode(ns) + "#" + encode(key);
            Share s = shares().get(id);
            if (s == null) {
                s = new Share(id, pt, -1, true);
                shares().put(id, s);
            } else if (!s.iface.equals(pt)) {
                throw ctx.error(h, "@Share '" + key + "' is declared as " + pt.displayName() + " here but as " + s.iface.displayName()
                        + " by another handler on " + target.name());
            }
            return new Arg(Mode.SHARE, pt, null, null, s);
        }

        private Arg local(MixinSpec.Handler h, MethodModel handler, int i, ClassDesc pt, Marks mk, int pos, String where) {
            boolean ref = isRef(pt);
            ClassDesc want = pt;
            if (ref) {
                want = refValueType(handler, i, pt);
                if (want == null) {
                    throw ctx.error(h, where + " is a raw LocalRef; declare the variable type as LocalRef<Type>");
                }
            }
            int ordinal = MixinSpec.integer(MixinSpec.element(mk.local, "ordinal"), -1);
            int index = MixinSpec.integer(MixinSpec.element(mk.local, "index"), -1);
            List<String> name = MixinSpec.strings(MixinSpec.element(mk.local, "name"));
            boolean argsOnly = MixinSpec.bool(MixinSpec.element(mk.local, "argsOnly"), false);
            LocalVars.Local l = select(h, locals().at(pos), want, ordinal, index, name, argsOnly, mk.coerce != null, where);
            return new Arg(ref ? Mode.REF : Mode.VALUE, pt, l, want, null);
        }

        private LocalVars.Local select(MixinSpec.Handler h, List<LocalVars.Local> all, ClassDesc want, int ordinal, int index, List<String> name,
                                       boolean argsOnly, boolean coerce, String where) {
            List<LocalVars.Local> scope = new ArrayList<>();
            for (LocalVars.Local l : all) {
                if (!l.receiver() && (!argsOnly || l.arg())) {
                    scope.add(l);
                }
            }
            if (index >= 0) {
                for (LocalVars.Local l : scope) {
                    if (l.slot() == index) {
                        if (!matches(l, want, coerce)) {
                            throw ctx.error(h, where + ": the variable in slot " + index + " has type " + l.type().displayName()
                                    + " but the parameter wants " + want.displayName());
                        }
                        return l;
                    }
                }
                throw ctx.error(h, where + ": no variable in slot " + index + " at this point; in scope: " + describe(scope));
            }
            List<LocalVars.Local> candidates = new ArrayList<>();
            for (LocalVars.Local l : scope) {
                if (matches(l, want, coerce)) {
                    candidates.add(l);
                }
            }
            if (!name.isEmpty()) {
                List<LocalVars.Local> named = new ArrayList<>();
                for (LocalVars.Local l : candidates) {
                    if (name.contains(l.name())) {
                        named.add(l);
                    }
                }
                if (named.isEmpty()) {
                    throw ctx.error(h, where + ": no variable named " + name + " of type " + want.displayName()
                            + " in scope (are local variable names compiled in?); in scope: " + describe(scope));
                }
                candidates = named;
            }
            if (ordinal >= 0) {
                if (ordinal >= candidates.size()) {
                    throw ctx.error(h, where + ": ordinal " + ordinal + " but only " + candidates.size() + " variable(s) of type "
                            + want.displayName() + " in scope; in scope: " + describe(scope));
                }
                return candidates.get(ordinal);
            }
            if (candidates.size() == 1) {
                return candidates.get(0);
            }
            if (candidates.isEmpty()) {
                throw ctx.error(h, where + ": no variable of type " + want.displayName() + " in scope; in scope: "
                        + describe(scope));
            }
            throw ctx.error(h, where + ": " + candidates.size() + " variables of type " + want.displayName()
                    + " in scope, set ordinal, index or name; candidates: " + describe(candidates));
        }

        private boolean matches(LocalVars.Local l, ClassDesc want, boolean coerce) {
            ClassDesc have = l.type();
            if (have.equals(want)) {
                return true;
            }
            if (intLike(want) && intLike(have)) {
                return coerce || have.equals(ConstantDescs.CD_int) && l.name() == null && !l.arg();
            }
            if (!coerce || have.isPrimitive() || want.isPrimitive()) {
                return false;
            }
            return InjectKind.assignable(ctx, have, want);
        }

        CodeTransform wrap(CodeTransform inner) {
            List<Share> fresh = new ArrayList<>();
            for (Share s : shares().values()) {
                if (s.fresh) {
                    fresh.add(s);
                }
            }
            if (fresh.isEmpty()) {
                return inner;
            }
            return new CodeTransform() {
                @Override
                public void accept(CodeBuilder cb, CodeElement ce) {
                    inner.accept(cb, ce);
                }

                @Override
                public void atStart(CodeBuilder cb) {
                    for (Share s : fresh) {
                        s.slot = cb.allocateLocal(TypeKind.REFERENCE);
                        ClassDesc impl = s.impl();
                        cb.new_(impl);
                        cb.dup();
                        cb.invokespecial(impl, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void));
                        cb.astore(s.slot);
                        s.ready = cb.newBoundLabel();
                    }
                    inner.atStart(cb);
                }

                @Override
                public void atEnd(CodeBuilder cb) {
                    inner.atEnd(cb);
                    Label end = cb.newBoundLabel();
                    for (Share s : fresh) {
                        cb.localVariable(s.slot, SHARE_PREFIX + s.id, s.iface, s.ready, end);
                    }
                }
            };
        }
    }

    private static boolean intLike(ClassDesc d) {
        return d.isPrimitive() && switch (d.descriptorString()) {
            case "I", "Z", "B", "C", "S" -> true;
            default -> false;
        };
    }

    private static String describe(List<LocalVars.Local> locals) {
        if (locals.isEmpty()) {
            return "none";
        }
        StringBuilder sb = new StringBuilder();
        for (LocalVars.Local l : locals) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(l.slot()).append(' ').append(l.name() == null ? "?" : l.name()).append(' ').append(l.type().displayName());
        }
        return sb.toString();
    }

    private static ClassDesc refValueType(MethodModel handler, int i, ClassDesc pt) {
        ClassDesc prim = REFS.get(pt);
        if (!prim.equals(ConstantDescs.CD_Object)) {
            return prim;
        }
        var sig = handler.findAttribute(Attributes.signature());
        if (sig.isEmpty()) {
            return null;
        }
        var args = sig.get().asMethodSignature().arguments();
        if (i >= args.size() || !(args.get(i) instanceof Signature.ClassTypeSig cts) || cts.typeArgs().isEmpty()) {
            return null;
        }
        if (cts.typeArgs().get(0) instanceof Signature.TypeArg.Bounded b) {
            return erase(b.boundType());
        }
        return ConstantDescs.CD_Object;
    }

    private static ClassDesc erase(Signature s) {
        return switch (s) {
            case Signature.ClassTypeSig c -> c.classDesc();
            case Signature.ArrayTypeSig a -> erase(a.componentSignature()).arrayType();
            default -> ConstantDescs.CD_Object;
        };
    }

    private static ClassDesc erased(ClassDesc valueType) {
        return valueType.isPrimitive() ? valueType : ConstantDescs.CD_Object;
    }

    static void push(CodeBuilder cb, Plan plan) {
        for (Arg a : plan.args) {
            switch (a.mode) {
                case VALUE -> cb.loadLocal(TypeKind.from(a.local.type()), a.local.slot());
                case REF -> {
                    ClassDesc impl = implOf(a.type);
                    cb.new_(impl);
                    cb.dup();
                    cb.loadLocal(TypeKind.from(a.local.type()), a.local.slot());
                    cb.invokespecial(impl, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void, erased(a.valueType)));
                    a.temp = cb.allocateLocal(TypeKind.REFERENCE);
                    cb.dup();
                    cb.astore(a.temp);
                }
                case SHARE -> {
                    if (a.share.slot < 0) {
                        throw new IllegalStateException("the kind's code transform must be wrapped with Session.wrap");
                    }
                    cb.aload(a.share.slot);
                }
                case CANCEL -> {
                    cb.new_(a.type);
                    cb.dup();
                    cb.ldc(plan.target.name());
                    cb.loadConstant(1);
                    cb.invokespecial(a.type, "<init>",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_boolean));
                    a.temp = cb.allocateLocal(TypeKind.REFERENCE);
                    cb.dup();
                    cb.astore(a.temp);
                }
            }
        }
    }

    static void finish(CodeBuilder cb, Plan plan) {
        for (Arg a : plan.args) {
            if (a.mode != Mode.REF) {
                continue;
            }
            cb.aload(a.temp);
            cb.invokeinterface(a.type, "get", MethodTypeDesc.of(erased(a.valueType)));
            if (!a.valueType.isPrimitive() && !a.valueType.equals(ConstantDescs.CD_Object)) {
                cb.checkcast(a.valueType);
            }
            cb.storeLocal(TypeKind.from(a.local.type()), a.local.slot());
        }
        ClassDesc ret = plan.target.type().returnType();
        for (Arg a : plan.args) {
            if (a.mode != Mode.CANCEL) {
                continue;
            }
            Label go = cb.newLabel();
            cb.aload(a.temp);
            cb.invokevirtual(InjectKind.CI, "isCancelled", MethodTypeDesc.of(ConstantDescs.CD_boolean));
            cb.ifeq(go);
            if (ret.equals(ConstantDescs.CD_void)) {
                cb.return_();
            } else {
                cb.aload(a.temp);
                if (ret.isPrimitive()) {
                    cb.invokevirtual(InjectKind.CIR, "getReturnValue" + ret.descriptorString(), MethodTypeDesc.of(ret));
                } else {
                    cb.invokevirtual(InjectKind.CIR, "getReturnValue", MethodTypeDesc.of(ConstantDescs.CD_Object));
                    cb.checkcast(ret);
                }
                cb.return_(TypeKind.from(ret));
            }
            cb.labelBinding(go);
        }
    }
}
