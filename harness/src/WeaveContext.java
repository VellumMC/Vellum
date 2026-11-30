import java.io.PrintStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.constant.ClassDesc;
import java.util.List;

final class WeaveContext {
    final ClassFile cf;
    final ClassModel target;
    final ClassDesc targetDesc;
    final List<MixinSpec.MixinInfo> mixins;
    final ClassLoader loader;
    final PrintStream log;
    private static final ThreadLocal<WeaveContext> CURRENT = new ThreadLocal<>();

    static WeaveContext current() {
        return CURRENT.get();
    }

    static void current(WeaveContext ctx) {
        CURRENT.set(ctx);
    }

    final java.util.Map<String, Object> scratch = new java.util.HashMap<>();

    WeaveContext(ClassFile cf, ClassModel target, List<MixinSpec.MixinInfo> mixins, ClassLoader loader, PrintStream log) {
        this.cf = cf;
        this.target = target;
        this.targetDesc = target.thisClass().asSymbol();
        this.mixins = mixins;
        this.loader = loader;
        this.log = log;
    }

    List<MixinSpec.Handler> handlers() {
        List<MixinSpec.Handler> out = new java.util.ArrayList<>();
        for (MixinSpec.MixinInfo m : mixins) {
            out.addAll(m.handlers);
        }
        out.sort(java.util.Comparator.comparingInt((MixinSpec.Handler h) -> h.mixin().priority).thenComparingInt(h -> h.mixin().order));
        return out;
    }

    MixinSpec.MixinError error(MixinSpec.Handler h, String message) {
        MixinSpec.MixinError e = new MixinSpec.MixinError("[" + h.mixin().modId + "] " + h.mixin().simpleName() + "#"
                + h.method().methodName().stringValue() + " -> " + MixinSpec.className(targetDesc) + ": " + message);
        e.mixin = h.mixin();
        return e;
    }
}
