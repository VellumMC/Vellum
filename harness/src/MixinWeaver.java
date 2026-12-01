import java.io.PrintStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class MixinWeaver {
    private MixinWeaver() {
    }

    static final class Registry {
        final Map<String, List<MixinSpec.MixinInfo>> byTarget = new HashMap<>();
        final Map<String, MixinSpec.MixinInfo> byMixin = new HashMap<>();
        final MemberWidening widening = new MemberWidening();
        int counter;
    }

    record Staged(MixinSpec.MixinInfo old, MixinSpec.MixinInfo fresh) {
    }

    static Staged stage(Registry r, MixinSpec.MixinInfo old, byte[] bytes, ClassLoader loader, StringBuilder problem) {
        MixinSpec.MixinInfo nw = MixinSpec.parse(old.modId, bytes, old.priority);
        if (nw == null) {
            problem.append("no longer a mixin");
            return null;
        }
        if (!nw.targets.equals(old.targets)) {
            problem.append("targets changed");
            return null;
        }
        MemberWidening scratch = new MemberWidening(loader);
        scratch.collect(nw);
        if (!r.widening.covers(scratch)) {
            problem.append("needs new member widening");
            return null;
        }
        nw.order = old.order;
        nw.required = old.required;
        nw.defaultRequire = old.defaultRequire;
        nw.plugin = old.plugin;
        nw.name = old.name;
        nw.config = old.config;
        return new Staged(old, nw);
    }

    static void install(Registry r, Staged s) {
        replace(r, s.old, s.fresh);
    }

    static void revert(Registry r, Staged s) {
        replace(r, s.fresh, s.old);
    }

    private static void replace(Registry r, MixinSpec.MixinInfo from, MixinSpec.MixinInfo to) {
        r.byMixin.put(from.name, to);
        for (List<MixinSpec.MixinInfo> l : r.byTarget.values()) {
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i) == from) {
                    l.set(i, to);
                }
            }
        }
    }

    static void register(Registry registry, String modId, byte[] mixinBytes, PrintStream log) {
        register(registry, modId, mixinBytes, 1000, true, 0, null, null, log);
    }

    static void register(Registry registry, String modId, byte[] mixinBytes, int configPriority, boolean required, int defaultRequire,
                         org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin plugin, String mixinName, PrintStream log) {
        MixinSpec.MixinInfo info = MixinSpec.parse(modId, mixinBytes, configPriority);
        if (info == null) {
            log.println("  mixin: class without @Mixin skipped in " + modId);
            return;
        }
        info.order = registry.counter++;
        info.required = required;
        info.defaultRequire = defaultRequire;
        info.plugin = plugin;
        String mixinDotted = mixinName != null ? mixinName : MixinSpec.className(info.desc).replace('/', '.');
        info.name = mixinDotted;
        registry.byMixin.put(mixinDotted, info);
        for (String t : info.targets) {
            if (plugin != null && !plugin.shouldApplyMixin(t.replace('/', '.'), mixinDotted)) {
                log.println("  mixin: " + mixinDotted + " skipped for " + t + " by the config plugin");
                continue;
            }
            List<MixinSpec.MixinInfo> known = registry.byTarget.computeIfAbsent(t, k -> new ArrayList<>());
            if (known.stream().anyMatch(o -> o.desc.equals(info.desc) && o.modId.equals(modId))) {
                log.println("  mixin: " + mixinDotted + " listed twice for " + t + ", second entry ignored");
                continue;
            }
            known.add(info);
            log.println("  mixin: " + MixinSpec.className(info.desc) + " -> " + t);
        }
        registry.widening.collect(info);
    }

    static byte[] apply(byte[] target, String dottedName, BootLoop.GenLoader loader) {
        if (loader.mixins == null) {
            return target;
        }
        return apply(target, dottedName, loader.mixins, loader);
    }

    static byte[] apply(byte[] target, String dottedName, Registry registry, ClassLoader loader) {
        List<MixinSpec.MixinInfo> all = registry.byTarget.get(dottedName.replace('.', '/'));
        if (all == null) {
            return target;
        }
        List<MixinSpec.MixinInfo> active = new ArrayList<>(all);
        while (!active.isEmpty()) {
            try {
                byte[] out = weave(target, active, loader, BootLoop.ERR);
                BootLoop.ERR.println("  mixin: woven " + active.size() + " mixin(s) into " + dottedName);
                return out;
            } catch (Throwable t) {
                BootLoop.ERR.println("  mixin weave failed for " + dottedName + ": " + t);
                t.printStackTrace(BootLoop.ERR);
                MixinSpec.MixinInfo bad = t instanceof MixinSpec.MixinError me ? me.mixin : null;
                if (bad == null && t instanceof MixinSpec.MixinError me2) {
                    bad = blamed(active, me2.getMessage());
                }
                List<MixinSpec.MixinInfo> blame = bad != null && active.contains(bad) ? List.of(bad) : active;
                for (MixinSpec.MixinInfo m : blame) {
                    var action = org.spongepowered.asm.mixin.extensibility.ErrorHandlers.onApplyError(loader, dottedName, t, PluginBridge.view(m),
                            m.required ? org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction.ERROR
                                    : org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction.WARN);
                    if (action == org.spongepowered.asm.mixin.extensibility.IMixinErrorHandler.ErrorAction.ERROR
                            && !Boolean.getBoolean("vellum.tolerant")) {
                        throw new LinkageError("required mixin failed for " + dottedName + ": " + t.getMessage(), t);
                    }
                }
                if (bad == null || !active.contains(bad)) {
                    return target;
                }
                BootLoop.ERR.println("  mixin: " + bad.name + " skipped for " + dottedName);
                active.remove(bad);
            }
        }
        return target;
    }

    private static MixinSpec.MixinInfo blamed(List<MixinSpec.MixinInfo> active, String message) {
        if (message == null || !message.startsWith("[") || message.indexOf(']') < 0 || message.indexOf('#') < 0) {
            return null;
        }
        String mod = message.substring(1, message.indexOf(']'));
        String simple = message.substring(message.indexOf(']') + 1, message.indexOf('#')).trim();
        for (MixinSpec.MixinInfo m : active) {
            if (m.modId.equals(mod) && m.simpleName().equals(simple)) {
                return m;
            }
        }
        return null;
    }

    static byte[] weave(byte[] targetBytes, List<MixinSpec.MixinInfo> mixins, ClassLoader loader, PrintStream log) {
        List<MixinSpec.MixinInfo> ordered = new ArrayList<>(mixins);
        ordered.sort(Comparator.comparingInt((MixinSpec.MixinInfo m) -> m.priority).thenComparingInt(m -> m.order));
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.defaultResolver().orElse(MergeInner.hierarchy()).orElse(ClassHierarchyResolver.ofResourceParsing(loader))));
        byte[] bytes = PluginBridge.run(targetBytes, ordered, false);
        ClassModel target = cf.parse(bytes);
        bytes = cf.transformClass(target, MergeFeatures.merge(new WeaveContext(cf, target, ordered, loader, log)));
        for (InjectionKind kind : MixinKinds.all()) {
            target = cf.parse(bytes);
            WeaveContext ctx = new WeaveContext(cf, target, ordered, loader, log);
            WeaveContext.current(ctx);
            List<MixinSpec.Handler> kindHandlers = new ArrayList<>();
            for (MixinSpec.Handler h : ctx.handlers()) {
                if (kind.handles(h.annotation())) {
                    kindHandlers.add(h);
                }
            }
            if (kindHandlers.isEmpty()) {
                continue;
            }
            ClassTransform patch = (cb, ce) -> {
                if (ce instanceof MethodModel m && m.code().isPresent()) {
                    List<MixinSpec.Handler> mine = new ArrayList<>();
                    for (MixinSpec.Handler h : kindHandlers) {
                        if (selects(h, m, ctx.target)) {
                            mine.add(h);
                        }
                    }
                    if (!mine.isEmpty()) {
                        MixinSpec.TargetMethod tm = new MixinSpec.TargetMethod(ctx.targetDesc, m,
                                m.flags().has(java.lang.reflect.AccessFlag.STATIC), m.methodTypeSymbol(), m.methodName().stringValue(),
                                ctx.target.flags().has(java.lang.reflect.AccessFlag.INTERFACE));
                        var transform = kind.transform(ctx, tm, m.code().get(), mine);
                        if (transform != null) {
                            cb.transformMethod(m, MethodTransform.transformingCode(InsnOps.keepAnnotations(transform)));
                            return;
                        }
                    }
                }
                cb.with(ce);
            };
            ClassTransform extra = ClassTransform.endHandler(cb -> kind.addMembers(ctx, cb, kindHandlers));
            bytes = cf.transformClass(target, patch.andThen(extra));
        }
        WeaveContext.current(null);
        return PluginBridge.run(bytes, ordered, true);
    }

    record Selector(String name, java.util.regex.Pattern namePattern, String desc, java.util.regex.Pattern descPattern, boolean matchAll) {
        boolean matches(MethodModel m) {
            String n = m.methodName().stringValue();
            if (name != null && !name.equals(n) || namePattern != null && !namePattern.matcher(n).find()) {
                return false;
            }
            String d = m.methodType().stringValue();
            if (descPattern != null && !descPattern.matcher(d).find()) {
                return false;
            }
            return desc == null || desc.equals(d) || desc.endsWith(")") && d.startsWith(desc);
        }
    }

    static Selector parseSelector(String text) {
        String s = text.strip();
        if (s.startsWith("/")) {
            int end = regexEnd(s, 0);
            java.util.regex.Pattern np = java.util.regex.Pattern.compile(s.substring(1, end));
            String rest = s.substring(end + 1).strip();
            java.util.regex.Pattern dp = null;
            String desc = null;
            if (rest.startsWith("desc=")) {
                rest = rest.substring(5).strip();
            }
            if (rest.startsWith("/")) {
                dp = java.util.regex.Pattern.compile(rest.substring(1, regexEnd(rest, 0)));
            } else if (!rest.isEmpty()) {
                desc = rest;
            }
            return new Selector(null, np, desc, dp, true);
        }
        s = s.replaceAll("\\s", "");
        int semi = s.indexOf(';');
        int dot = s.lastIndexOf('.');
        if (dot > -1 && (s.indexOf('(') < 0 || dot < s.indexOf('('))) {
            s = s.substring(dot + 1);
        } else if (semi > -1 && s.startsWith("L")) {
            s = s.substring(semi + 1);
        }
        String desc = null;
        int paren = s.indexOf('(');
        if (paren > -1) {
            desc = s.substring(paren);
            s = s.substring(0, paren);
        }
        boolean all = s.endsWith("*");
        if (all) {
            s = s.substring(0, s.length() - 1);
        }
        return new Selector(s.isEmpty() ? null : s, null, desc, null, all);
    }

    private static int regexEnd(String s, int open) {
        for (int i = open + 1; i < s.length(); i++) {
            if (s.charAt(i) == '\\') {
                i++;
            } else if (s.charAt(i) == '/') {
                return i;
            }
        }
        throw new MixinSpec.MixinError("unterminated regular expression in selector '" + s + "'");
    }

    private static boolean returnKindFits(MixinSpec.Handler h, MethodModel m) {
        if (!h.annotation().equals(MixinSpec.INJECT)) {
            return true;
        }
        boolean isVoid = m.methodTypeSymbol().returnType().equals(java.lang.constant.ConstantDescs.CD_void);
        for (java.lang.constant.ClassDesc p : h.method().methodTypeSymbol().parameterList()) {
            String d = p.descriptorString();
            if (d.equals("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;")) {
                return !isVoid;
            }
            if (d.equals("Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;")) {
                return isVoid;
            }
        }
        return true;
    }

    static boolean selects(MixinSpec.Handler h, MethodModel m, ClassModel owner) {
        for (String sel : h.selectors()) {
            Selector s = parseSelector(sel);
            if (!s.matches(m) || m.methodName().stringValue().startsWith("vellum$")) {
                continue;
            }
            if (s.matchAll()) {
                // A wildcard means the methods written in the source, not the compiler's bridge with erased argument types.
                if (!returnKindFits(h, m) || m.flags().has(java.lang.reflect.AccessFlag.BRIDGE)) {
                    continue;
                }
                if (m.flags().has(java.lang.reflect.AccessFlag.STATIC) == h.isStatic()) {
                    return true;
                }
                continue;
            }
            for (MethodModel other : owner.methods()) {
                if (other.code().isPresent() && s.matches(other)) {
                    if (other == m) {
                        return true;
                    }
                    break;
                }
            }
        }
        return false;
    }
}
