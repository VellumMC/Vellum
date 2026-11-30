import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ConstantDescs;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import vellum.link.LinkContext;

final class SwapTrial {
    private SwapTrial() {
    }

    static byte[] bump(byte[] model, double add) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(model), ClassTransform.transformingMethodBodies(m -> m.methodName().equalsString("sqrt")
                && m.methodType().equalsString("(F)F"), (cb, ce) -> {
            cb.with(ce);
            if (ce instanceof InvokeInstruction i && i.owner().asInternalName().equals("java/lang/Math") && i.name().equalsString("sqrt")) {
                cb.ldc(add);
                cb.dadd();
            }
        }));
    }

    static void run(BootLoop.GenLoader loader) {
        PrintStreamHolder.log("swap trial start");
        try {
            String cls = System.getProperty("vellum.trial.class", "net.minecraft.util.Mth");
            Class<?> c = loader.loaded(cls);
            byte[] model = loader.link.model(cls);
            if (c == null || model == null) {
                BootLoop.ERR.println("  swap trial: " + cls + " is not loaded or not shelled (set -Dvellum.shell=" + cls + ")");
                return;
            }
            Method sqrt = c.getMethod("sqrt", float.class);
            float before = (float) sqrt.invoke(null, 4f);
            var cl = ManagementFactory.getClassLoadingMXBean();
            System.gc();
            long loaded0 = cl.getLoadedClassCount();
            long unloaded0 = cl.getUnloadedClassCount();
            long t0 = System.nanoTime();
            int bad = 0;
            for (int k = 1; k <= 200; k++) {
                LinkContext.SwapResult r = loader.link.swap(cls, bump(model, k));
                float v = (float) sqrt.invoke(null, 4f);
                if (!r.ok() || v != 2f + k) {
                    bad++;
                    if (bad < 4) {
                        BootLoop.ERR.println("  swap trial: iteration " + k + " gave " + v + " " + r);
                    }
                }
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            LinkContext.SwapResult back = loader.link.swap(cls, model);
            float restored = (float) sqrt.invoke(null, 4f);
            for (int i = 0; i < 4; i++) {
                System.gc();
                Thread.sleep(100);
            }
            BootLoop.ERR.println("  swap trial: " + cls + " sqrt(4) before=" + before + " restored=" + restored + " (" + back.ok() + "), 200 live swaps in "
                    + ms + " ms, wrong=" + bad + ", loaded +" + (cl.getLoadedClassCount() - loaded0) + ", unloaded +"
                    + (cl.getUnloadedClassCount() - unloaded0));
        } catch (Throwable t) {
            BootLoop.ERR.println("  swap trial failed: " + t);
            t.printStackTrace(BootLoop.ERR);
        }
    }

    static final class PrintStreamHolder {
        static void log(String s) {
            BootLoop.ERR.println("  " + s);
        }
    }
}
