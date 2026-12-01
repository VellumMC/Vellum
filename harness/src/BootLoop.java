import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.management.ClassLoadingMXBean;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

public class BootLoop {
    static final class ExitSignal extends Error {
        ExitSignal(int code) {
            super("exit " + code, null, false, false);
        }
    }

    static final PrintStream ERR = System.err;
    static volatile int exitCode = Integer.MIN_VALUE;
    static volatile CountDownLatch ready = new CountDownLatch(1);

    static final java.util.concurrent.atomic.AtomicLong CLS = new java.util.concurrent.atomic.AtomicLong();
    static final java.util.concurrent.atomic.AtomicLong BYTES = new java.util.concurrent.atomic.AtomicLong();
    static final java.util.concurrent.atomic.AtomicLong READ_NS = new java.util.concurrent.atomic.AtomicLong();
    static final java.util.concurrent.atomic.AtomicLong REWRITE_NS = new java.util.concurrent.atomic.AtomicLong();
    static final java.util.concurrent.atomic.AtomicLong DEFINE_NS = new java.util.concurrent.atomic.AtomicLong();
    static final ThreadLocal<long[]> CHILD = ThreadLocal.withInitial(() -> new long[1]);

    public static void exit(int code) {
        exitCode = code;
        throw new ExitSignal(code);
    }

    static final class GenLoader extends URLClassLoader implements vellum.link.LinkOwner {
        static {
            ClassLoader.registerAsParallelCapable();
        }

        private final ClassLoader base;
        final vellum.link.LinkContext link = new vellum.link.LinkContext();
        MixinWeaver.Registry mixins;
        volatile String fingerprint;
        volatile java.util.Set<String> liveTargets = java.util.Set.of();
        volatile java.util.Map<String, ModLoader.ModClassLoader> owners;
        volatile AccessWidener widener;
        final java.util.List<ModLoader.ModClassLoader> mods = new java.util.concurrent.CopyOnWriteArrayList<>();

        GenLoader(URL[] urls, ClassLoader parent, ClassLoader base) {
            super(urls, parent);
            this.base = base;
            this.link.fallback = base;
        }

        private Class<?> defineInOwner(String name, byte[] gen) {
            for (int d = name.lastIndexOf('$'); d > 0; d = name.lastIndexOf('$', d - 1)) {
                String prefix = name.substring(0, d).replace('.', '/') + ".class";
                for (ModLoader.ModClassLoader m : mods) {
                    if (m.findResource(prefix) != null) {
                        return m.defineGenerated(name, gen);
                    }
                }
            }
            return null;
        }

        byte[] process(String name, byte[] raw) {
            byte[] b = rewrite(raw, this);
            if (name.equals("net.minecraft.client.Minecraft")) {
                b = ModLoader.hookClientInit(b);
            }
            if (name.equals(AtlasHooks.SPRITE_LOADER)) {
                b = AtlasHooks.instrument(b);
            }
            AccessWidener aw = widener;
            if (aw != null) {
                b = aw.apply(b, name.replace('.', '/'));
            }
            b = MemberWidening.apply(b, name, mixins);
            b = MixinWeaver.apply(b, name, this);
            if (GameHooks.applies(name)) {
                b = GameHooks.instrument(name, b);
            }
            return UiHooks.instrument(name, InputHooks.instrument(name, AutoInstallHooks.instrument(name, JournalHooks.instrument(name, rewrite(b, this)))), this);
        }

        @Override
        public vellum.link.LinkContext linkContext() {
            return link;
        }

        Class<?> loaded(String name) {
            return findLoadedClass(name);
        }

        @Override
        public URL getResource(String name) {
            URL u = super.getResource(name);
            for (ModLoader.ModClassLoader m : mods) {
                if (u != null) {
                    break;
                }
                u = m.findResource(name);
            }
            return u;
        }

        @Override
        public java.util.Enumeration<URL> getResources(String name) throws IOException {
            java.util.List<URL> out = new ArrayList<>(java.util.Collections.list(super.getResources(name)));
            for (ModLoader.ModClassLoader m : mods) {
                out.addAll(java.util.Collections.list(m.findResources(name)));
            }
            return java.util.Collections.enumeration(out);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    if (name.startsWith("java.") || name.indexOf('.') < 0) {
                        return super.loadClass(name, resolve);
                    }
                    if (name.startsWith("com.sun.jna.") || name.startsWith("io.netty.") || name.startsWith("oshi.")
                            || name.startsWith("org.lwjgl.") || name.startsWith("com.mojang.jtracy.")) {
                        return base.loadClass(name);
                    }
                    byte[] gen = MergeInner.generated(name);
                    if (gen != null) {
                        c = defineInOwner(name, gen);
                        if (c == null) {
                            c = defineClass(name, gen, 0, gen.length);
                        }
                        if (resolve) {
                            resolveClass(c);
                        }
                        return c;
                    }
                    URL u = findResource(name.replace('.', '/') + ".class");
                    if (u == null) {
                        java.util.Map<String, ModLoader.ModClassLoader> index = owners;
                        ModLoader.ModClassLoader owner = index == null ? null : index.get(name);
                        if (owner != null && getParent().getResource(name.replace('.', '/') + ".class") == null) {
                            Class<?> found = owner.findLocal(name);
                            if (found != null) {
                                return found;
                            }
                        }
                        try {
                            return super.loadClass(name, resolve);
                        } catch (ClassNotFoundException e) {
                            for (ModLoader.ModClassLoader m : mods) {
                                Class<?> found = m.findLocal(name);
                                if (found != null) {
                                    return found;
                                }
                            }
                            throw e;
                        }
                    }
                    long[] child = CHILD.get();
                    long saved = child[0];
                    child[0] = 0;
                    long t0 = System.nanoTime();
                    String fp = fingerprint;
                    long stamp = fp == null ? 0 : ClassCache.stamp(u);
                    ClassCache.Entry hitEntry = stamp == 0 ? null : ClassCache.get(name, stamp, fp);
                    byte[] cached = hitEntry == null ? null : hitEntry.bytes();
                    if (cached != null) {
                        if (hitEntry.model() != null) {
                            link.adopt(name, hitEntry.model(), this);
                        }
                        long t2 = System.nanoTime();
                        c = defineClass(name, cached, 0, cached.length);
                        long t3 = System.nanoTime();
                        CLS.incrementAndGet();
                        HITS.incrementAndGet();
                        DEFINE_NS.addAndGet((t3 - t2) - child[0]);
                        child[0] = saved + (t3 - t0);
                    } else {
                        try (InputStream in = u.openStream()) {
                            byte[] raw = in.readAllBytes();
                            long t1 = System.nanoTime();
                            byte[] b = process(name, raw);
                            byte[] model = null;
                            if (shellSelected(name) || liveTargets.contains(name)) {
                                byte[] shell = link.shell(name, b, this);
                                if (shell != null) {
                                    model = b;
                                    b = shell;
                                }
                            }
                            long t2 = System.nanoTime();
                            if (stamp != 0) {
                                ClassCache.put(name, stamp, fp, b, model);
                            }
                            c = defineClass(name, b, 0, b.length);
                            long t3 = System.nanoTime();
                            CLS.incrementAndGet();
                            BYTES.addAndGet(raw.length);
                            READ_NS.addAndGet(t1 - t0);
                            REWRITE_NS.addAndGet(t2 - t1);
                            DEFINE_NS.addAndGet((t3 - t2) - child[0]);
                            child[0] = saved + (t3 - t0);
                        } catch (IOException e) {
                            throw new ClassNotFoundException(name, e);
                        }
                    }
                }
                if (resolve) {
                    resolveClass(c);
                }
                return c;
            }
        }
    }

    static final String[] SHELLS = System.getProperty("vellum.shell", "").isEmpty() ? new String[0]
            : System.getProperty("vellum.shell").split(",");

    static boolean shellSelected(String name) {
        for (String s : SHELLS) {
            if (name.equals(s) || s.endsWith(".") && name.startsWith(s)) {
                return true;
            }
        }
        return false;
    }

    static final java.util.concurrent.atomic.AtomicInteger HITS = new java.util.concurrent.atomic.AtomicInteger();

    static final class ClassCache {
        record Entry(long stamp, String fingerprint, byte[] bytes, byte[] model) {
        }

        static final java.util.Map<String, Entry> ENTRIES = new java.util.concurrent.ConcurrentHashMap<>();

        static long stamp(URL u) {
            if (!u.getProtocol().equals("jar")) {
                return 0;
            }
            try {
                java.util.jar.JarEntry e = ((java.net.JarURLConnection) u.openConnection()).getJarEntry();
                return e == null ? 0 : (e.getCrc() << 20 ^ e.getSize() ^ e.getTime()) | 1;
            } catch (IOException ex) {
                return 0;
            }
        }

        static Entry get(String name, long stamp, String fingerprint) {
            Entry e = ENTRIES.get(name);
            return e != null && e.stamp == stamp && e.fingerprint.equals(fingerprint) ? e : null;
        }

        static void put(String name, long stamp, String fingerprint, byte[] bytes, byte[] model) {
            ENTRIES.put(name, new Entry(stamp, fingerprint, bytes, model));
        }
    }

    static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i <= hay.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    static final byte[] SYSTEM = "java/lang/System".getBytes(StandardCharsets.UTF_8);
    static final byte[] EXIT = "exit".getBytes(StandardCharsets.UTF_8);

    static final byte[] HOOK = "addShutdownHook".getBytes(StandardCharsets.UTF_8);

    static final byte[] JFR = "jdk/jfr/FlightRecorder".getBytes(StandardCharsets.UTF_8);

    static final java.util.List<Thread> hooks = new ArrayList<>();

    public static synchronized void addHook(Runtime runtime, Thread hook) {
        hooks.add(hook);
    }

    static void runHooks() {
        List<Thread> copy;
        synchronized (BootLoop.class) {
            copy = new ArrayList<>(hooks);
            hooks.clear();
        }
        for (Thread h : copy) {
            Thread runner = new Thread(h::run, "hook-" + h.getName());
            runner.setDaemon(true);
            runner.start();
            try {
                runner.join(5000);
            } catch (InterruptedException e) {
                return;
            }
            if (runner.isAlive()) {
                ERR.println("  hook " + h.getName() + " still running");
            }
        }
        ERR.println("  ran " + copy.size() + " shutdown hooks");
    }

    static final byte[] SDL = "org/lwjgl/sdl/SDL".getBytes(StandardCharsets.UTF_8);
    static final byte[] EXEC = "java/util/concurrent/Executors".getBytes(StandardCharsets.UTF_8);
    static final byte[] HTTP = "java/net/http/HttpClient".getBytes(StandardCharsets.UTF_8);
    static final byte[] NETURL = "java/net/URL".getBytes(StandardCharsets.UTF_8);
    static final byte[] HTTPS = "javax/net/ssl/HttpsURLConnection".getBytes(StandardCharsets.UTF_8);

    static final java.util.List<Object> executors = new ArrayList<>();

    static final class WrappedExecutor implements java.util.concurrent.Executor {
        volatile java.util.concurrent.Executor delegate;

        WrappedExecutor(java.util.concurrent.Executor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable r) {
            java.util.concurrent.Executor d = delegate;
            if (d == null) {
                throw new java.util.concurrent.RejectedExecutionException("generation ended");
            }
            d.execute(r);
        }
    }

    static final java.util.List<WrappedExecutor> wrapped = new ArrayList<>();

    public static synchronized java.util.concurrent.Executor wrapExecutor(java.util.concurrent.Executor e) {
        WrappedExecutor w = new WrappedExecutor(e);
        wrapped.add(w);
        return w;
    }

    public static synchronized void recordExecutor(Object executor) {
        if (executor != null) {
            executors.add(executor);
        }
    }

    static boolean owned(Object o, ClassLoader gen) {
        if (o == null) {
            return false;
        }
        for (ClassLoader c = (o instanceof Class<?> k ? k : o.getClass()).getClassLoader(); c != null; c = c.getParent()) {
            if (c == gen) {
                return true;
            }
        }
        return false;
    }

    static int closeWatchServices(Thread[] threads, int n) {
        int closed = 0;
        try {
            java.lang.reflect.Field holder = Thread.class.getDeclaredField("holder");
            holder.setAccessible(true);
            Class<?> fh = Class.forName("java.lang.Thread$FieldHolder");
            java.lang.reflect.Field task = fh.getDeclaredField("task");
            task.setAccessible(true);
            for (int k = 0; k < n; k++) {
                Object h = holder.get(threads[k]);
                Object t = h == null ? null : task.get(h);
                if (t == null) {
                    continue;
                }
                for (Class<?> c = t.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                        if (java.nio.file.WatchService.class.isAssignableFrom(f.getType())) {
                            f.setAccessible(true);
                            Object w = f.get(t);
                            if (w != null) {
                                ((java.nio.file.WatchService) w).close();
                                closed++;
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            ERR.println("  could not close watch services: " + t);
        }
        return closed;
    }

    static int stopTimers(ClassLoader gen) {
        int stopped = 0;
        try {
            Class<?> tt = Class.forName("java.util.TimerThread");
            java.lang.reflect.Field qf = tt.getDeclaredField("queue");
            java.lang.reflect.Field flag = tt.getDeclaredField("newTasksMayBeScheduled");
            qf.setAccessible(true);
            flag.setAccessible(true);
            Class<?> tq = Class.forName("java.util.TaskQueue");
            java.lang.reflect.Field arr = tq.getDeclaredField("queue");
            java.lang.reflect.Method clear = tq.getDeclaredMethod("clear");
            arr.setAccessible(true);
            clear.setAccessible(true);
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t.getClass() != tt) {
                    continue;
                }
                Object q = qf.get(t);
                boolean ours = t.getContextClassLoader() == gen;
                synchronized (q) {
                    for (Object task : (Object[]) arr.get(q)) {
                        ours |= owned(task, gen);
                    }
                    if (ours) {
                        flag.setBoolean(t, false);
                        clear.invoke(q);
                        q.notifyAll();
                        stopped++;
                    }
                }
            }
        } catch (Throwable t) {
            ERR.println("  could not stop timers: " + t);
        }
        return stopped;
    }

    static int clearThreadLocals(ClassLoader gen) {
        int cleared = 0;
        try {
            java.lang.reflect.Field tl = Thread.class.getDeclaredField("threadLocals");
            tl.setAccessible(true);
            Class<?> mapClass = Class.forName("java.lang.ThreadLocal$ThreadLocalMap");
            java.lang.reflect.Field table = mapClass.getDeclaredField("table");
            table.setAccessible(true);
            Class<?> entry = Class.forName("java.lang.ThreadLocal$ThreadLocalMap$Entry");
            java.lang.reflect.Field value = entry.getDeclaredField("value");
            value.setAccessible(true);
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                Object map = tl.get(t);
                if (map == null) {
                    continue;
                }
                for (Object e : (Object[]) table.get(map)) {
                    if (e != null && (owned(value.get(e), gen) || owned(((java.lang.ref.Reference<?>) e).get(), gen))) {
                        value.set(e, null);
                        cleared++;
                    }
                }
            }
        } catch (Throwable t) {
            ERR.println("  could not clear thread locals: " + t);
        }
        return cleared;
    }

    static void releaseExecutors() {
        synchronized (BootLoop.class) {
            for (WrappedExecutor w : wrapped) {
                w.delegate = null;
            }
            wrapped.clear();
        }
        List<Object> copy;
        synchronized (BootLoop.class) {
            copy = new ArrayList<>(executors);
            executors.clear();
        }
        for (Object e : copy) {
            try {
                if (e instanceof java.net.http.HttpClient hc) {
                    hc.shutdownNow();
                } else {
                    ((java.util.concurrent.ExecutorService) e).shutdownNow();
                }
            } catch (Throwable t) {
                ERR.println("  could not shut down executor: " + t);
            }
        }
        ERR.println("  shut down " + copy.size() + " tracked executors, " + copy.stream().filter(x -> x instanceof java.net.http.HttpClient).count() + " http clients");
    }
    static volatile ClassLoader baseCl;
    static boolean sdlReady;

    static Object sdl(String cls, String name, Class<?>[] types, Object... args) {
        try {
            return Class.forName(cls, true, baseCl).getMethod(name, types).invoke(null, args);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static synchronized boolean SDL_Init(int flags) {
        if (!sdlReady) {
            sdlReady = (boolean) sdl("org.lwjgl.sdl.SDLInit", "SDL_Init", new Class<?>[]{int.class}, flags);
        }
        return sdlReady;
    }

    public static void SDL_Quit() {
    }

    static final java.util.Map<Long, Object> upcalls = new java.util.LinkedHashMap<>();

    static int upcallCount;

    public static synchronized void recordUpcall(long address, Object target) {
        if (upcallCount++ < 3) {
            ERR.println("  recordUpcall " + address + " " + target.getClass().getName());
        }
        upcalls.put(address, target);
    }

    public static synchronized void noteUpcallFree(long address) {
        upcalls.remove(address);
    }

    static void resetNativeCallbackSlots() {
        try {
            Class<?> type = Class.forName("org.lwjgl.sdl.SDL_LogOutputFunctionI", true, baseCl);
            sdl("org.lwjgl.sdl.SDLLog", "SDL_SetLogOutputFunction", new Class<?>[]{type, long.class}, null, 0L);
        } catch (Throwable t) {
            ERR.println("  could not reset SDL log function: " + t);
        }
        try {
            Class<?> type = Class.forName("org.lwjgl.openal.SOFTSystemEventProcI", true, baseCl);
            sdl("org.lwjgl.openal.SOFTSystemEvents", "alcEventCallbackSOFT", new Class<?>[]{type, long.class}, null, 0L);
        } catch (Throwable t) {
            ERR.println("  could not reset OpenAL event callback: " + t);
        }
    }

    static void releaseNativeCallbacks() {
        resetNativeCallbackSlots();
        List<Long> addresses;
        synchronized (BootLoop.class) {
            addresses = new ArrayList<>(upcalls.keySet());
        }
        for (long a : addresses) {
            try {
                sdl("org.lwjgl.system.Callback", "free", new Class<?>[]{long.class}, a);
            } catch (Throwable t) {
                ERR.println("  could not free native callback: " + t);
            }
        }
        ERR.println("  freed " + addresses.size() + " leftover native callbacks");
        synchronized (BootLoop.class) {
            upcalls.clear();
        }
    }

    static final class BaseLoader extends URLClassLoader {
        BaseLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (name.equals("org.lwjgl.system.Upcalls")) {
                URL u = findResource(name.replace('.', '/') + ".class");
                if (u != null) {
                    try (InputStream in = u.openStream()) {
                        byte[] b = transformUpcalls(in.readAllBytes(), this);
                        ERR.println("  rewrote org.lwjgl.system.Upcalls (" + b.length + " bytes)");
                        return defineClass(name, b, 0, b.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
            }
            return super.findClass(name);
        }
    }

    static byte[] transformUpcalls(byte[] b, ClassLoader loader) {
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.defaultResolver().orElse(ClassHierarchyResolver.ofResourceParsing(loader))));
        boolean[] prologue = {false};
        int[] applied = {0, 0};
        CodeTransform createX = (cb, ce) -> {
            if (ce instanceof ReturnInstruction r && r.opcode() == Opcode.LRETURN) {
                applied[0]++;
                cb.dup2();
                cb.aload(1);
                cb.invokestatic(ClassDesc.of("BootLoop"), "recordUpcall", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_long, ConstantDescs.CD_Object));
            }
            cb.with(ce);
        };
        CodeTransform freeX = (cb, ce) -> {
            if (!prologue[0] && ce instanceof Instruction) {
                prologue[0] = true;
                applied[1]++;
                cb.lload(0);
                cb.invokestatic(ClassDesc.of("BootLoop"), "noteUpcallFree", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_long));
            }
            cb.with(ce);
        };
        ClassTransform t = (cb, ce) -> {
            if (ce instanceof MethodModel mm) {
                if (mm.methodName().equalsString("upcallCreate")) {
                    cb.transformMethod(mm, MethodTransform.transformingCode(createX));
                    return;
                }
                if (mm.methodName().equalsString("upcallFree")) {
                    cb.transformMethod(mm, MethodTransform.transformingCode(freeX));
                    return;
                }
            }
            cb.with(ce);
        };
        byte[] out = cf.transformClass(cf.parse(b), t);
        ERR.println("  upcall hooks applied: create=" + applied[0] + " free=" + applied[1]);
        return out;
    }

    static void resetLwjglConfiguration() {
        try {
            Class<?> cfg = Class.forName("org.lwjgl.system.Configuration", true, baseCl);
            for (Field f : cfg.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == cfg) {
                    f.setAccessible(true);
                    Object c = f.get(null);
                    cfg.getMethod("set", Object.class).invoke(c, (Object) null);
                }
            }
        } catch (Throwable t) {
            ERR.println("  could not reset LWJGL configuration: " + t);
        }
    }

    static boolean glLoaded;

    public static synchronized boolean SDL_GL_LoadLibrary(CharSequence path) {
        if (!glLoaded) {
            glLoaded = (boolean) sdl("org.lwjgl.sdl.SDLVideo", "SDL_GL_LoadLibrary", new Class<?>[]{CharSequence.class}, path);
        }
        return glLoaded;
    }

    public static void SDL_GL_UnloadLibrary() {
    }

    static final java.util.Map<Long, Long> keptWindows = new java.util.LinkedHashMap<>();

    public static synchronized long SDL_CreateWindow(CharSequence title, int w, int h, long flags) {
        Long handle = keptWindows.get(flags);
        if (handle == null) {
            handle = (long) sdl("org.lwjgl.sdl.SDLVideo", "SDL_CreateWindow",
                    new Class<?>[]{CharSequence.class, int.class, int.class, long.class}, title, w, h, flags);
            keptWindows.put(flags, handle);
            ERR.println("  window created handle=0x" + Long.toHexString(handle) + " flags=0x" + Long.toHexString(flags));
        } else {
            ERR.println("  window reused handle=0x" + Long.toHexString(handle) + " flags=0x" + Long.toHexString(flags));
        }
        return handle;
    }

    public static synchronized void SDL_DestroyWindow(long window) {
        if (!keptWindows.containsValue(window)) {
            sdl("org.lwjgl.sdl.SDLVideo", "SDL_DestroyWindow", new Class<?>[]{long.class}, window);
        }
    }

    static {
        vellum.hooks.ReloadState.logger = s -> ERR.println(s);
    }

    static void screenCall(String method, Class<?>[] types, Object... args) {
        try {
            Class.forName("vellum.screen.ReloadScreen", true, baseCl).getMethod(method, types).invoke(null, args);
        } catch (Throwable t) {
            ERR.println("  reload screen " + method + " failed: " + t);
        }
    }

    static synchronized void showReloadScreen() {
        for (var e : keptWindows.entrySet()) {
            if ((e.getKey() & 0x8) == 0) {
                screenCall("start", new Class<?>[]{long.class}, e.getValue());
                return;
            }
        }
    }

    static void hideReloadScreen() {
        screenCall("stop", new Class<?>[0]);
    }

    public static boolean SDL_GL_MakeCurrent(long window, long context) {
        if (context != 0) {
            synchronized (BootLoop.class) {
                for (var en : keptWindows.entrySet()) {
                    if (en.getValue() == window && (en.getKey() & 0x8) == 0) {
                        hideReloadScreen();
                        vellum.hooks.ReloadState.set(0.5f, "Reloading resources");
                    }
                }
            }
        }
        return (boolean) sdl("org.lwjgl.sdl.SDLVideo", "SDL_GL_MakeCurrent", new Class<?>[]{long.class, long.class}, window, context);
    }

    public static void clientInit() {
        vellum.hooks.ReloadState.set(0.4f, "Initialising mods");
        ModLoader.runPending();
    }

    public static void jfraddListener(jdk.jfr.FlightRecorderListener listener) {
    }

    public static void jfraddPeriodicEvent(Class<?> event, Runnable hook) {
    }

    public static void jfrregister(Class<?> event) {
    }

    static byte[] rewrite(byte[] b, ClassLoader loader) {
        if (!(contains(b, SYSTEM) && contains(b, EXIT)) && !contains(b, HOOK) && !contains(b, JFR) && !contains(b, SDL) && !contains(b, EXEC)
                && !contains(b, HTTP) && !contains(b, NETURL)) {
            return b;
        }
        final boolean urls = !contains(b, HTTPS);
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.defaultResolver().orElse(ClassHierarchyResolver.ofResourceParsing(loader))));
        return cf.transformClass(cf.parse(b), ClassTransform.transformingMethodBodies((cb, ce) -> {
            if (ce instanceof InvokeInstruction i) {
                String owner = i.owner().asInternalName();
                if (i.opcode() == Opcode.INVOKESTATIC && owner.equals("java/lang/System") && i.name().equalsString("exit")) {
                    cb.invokestatic(ClassDesc.of("BootLoop"), "exit", MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_int));
                    return;
                }
                if (i.opcode() == Opcode.INVOKESTATIC && ((owner.equals("org/lwjgl/sdl/SDLInit")
                        && (i.name().equalsString("SDL_Init") || i.name().equalsString("SDL_Quit")))
                        || (owner.equals("org/lwjgl/sdl/SDLVideo")
                        && (i.name().equalsString("SDL_CreateWindow") || i.name().equalsString("SDL_DestroyWindow")
                        || i.name().equalsString("SDL_GL_LoadLibrary") || i.name().equalsString("SDL_GL_UnloadLibrary")
                        || i.name().equalsString("SDL_GL_MakeCurrent"))))) {
                    cb.invokestatic(ClassDesc.of("BootLoop"), i.name().stringValue(), i.typeSymbol());
                    return;
                }
                if (i.opcode() == Opcode.INVOKESTATIC && owner.equals("java/util/concurrent/Executors")
                        && i.name().stringValue().startsWith("new")
                        && (i.typeSymbol().returnType().descriptorString().equals("Ljava/util/concurrent/ExecutorService;")
                        || i.typeSymbol().returnType().descriptorString().equals("Ljava/util/concurrent/ScheduledExecutorService;"))) {
                    cb.with(ce);
                    cb.dup();
                    cb.invokestatic(ClassDesc.of("BootLoop"), "recordExecutor",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object));
                    return;
                }
                if (i.opcode() == Opcode.INVOKEINTERFACE && owner.equals("java/net/http/HttpClient$Builder")
                        && i.name().equalsString("executor")) {
                    cb.invokestatic(ClassDesc.of("BootLoop"), "wrapExecutor", MethodTypeDesc.of(
                            ClassDesc.of("java.util.concurrent.Executor"), ClassDesc.of("java.util.concurrent.Executor")));
                    cb.with(ce);
                    return;
                }
                if ((i.opcode() == Opcode.INVOKEINTERFACE && owner.equals("java/net/http/HttpClient$Builder")
                        && i.name().equalsString("build")) || (i.opcode() == Opcode.INVOKESTATIC
                        && owner.equals("java/net/http/HttpClient") && i.name().equalsString("newHttpClient"))) {
                    cb.with(ce);
                    cb.dup();
                    cb.invokestatic(ClassDesc.of("BootLoop"), "recordExecutor",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object));
                    return;
                }
                if (urls && i.opcode() == Opcode.INVOKEVIRTUAL && owner.equals("java/net/URL")
                        && i.name().equalsString("openConnection") && i.type().equalsString("()Ljava/net/URLConnection;")) {
                    cb.invokestatic(ClassDesc.of("HttpCache"), "openConnection", MethodTypeDesc.of(
                            ClassDesc.of("java.net.URLConnection"), ClassDesc.of("java.net.URL")));
                    return;
                }
                if (urls && i.opcode() == Opcode.INVOKEVIRTUAL && owner.equals("java/net/URL")
                        && i.name().equalsString("openStream") && i.type().equalsString("()Ljava/io/InputStream;")) {
                    cb.invokestatic(ClassDesc.of("HttpCache"), "openStream", MethodTypeDesc.of(
                            ClassDesc.of("java.io.InputStream"), ClassDesc.of("java.net.URL")));
                    return;
                }
                if (i.opcode() == Opcode.INVOKESTATIC && owner.equals("jdk/jfr/FlightRecorder")
                        && (i.name().equalsString("addListener") || i.name().equalsString("addPeriodicEvent")
                        || i.name().equalsString("register"))) {
                    cb.invokestatic(ClassDesc.of("BootLoop"), "jfr" + i.name().stringValue(), i.typeSymbol());
                    return;
                }
                if (i.opcode() == Opcode.INVOKEVIRTUAL && owner.equals("java/lang/Runtime") && i.name().equalsString("addShutdownHook")) {
                    cb.invokestatic(ClassDesc.of("BootLoop"), "addHook",
                            MethodTypeDesc.of(ConstantDescs.CD_void, ClassDesc.of("java.lang.Runtime"), ClassDesc.of("java.lang.Thread")));
                    return;
                }
            }
            cb.with(ce);
        }));
    }

    static final class Tee extends PrintStream {
        Tee(OutputStream out) {
            super(out, true);
        }

        private final StringBuilder line = new StringBuilder();

        @Override
        public void write(byte[] buf, int off, int len) {
            super.write(buf, off, len);
            line.append(new String(buf, off, len, StandardCharsets.UTF_8));
            if (line.indexOf("Done (") >= 0) {
                ready.countDown();
                line.setLength(0);
            }
            if (line.length() > 4096) {
                line.delete(0, line.length() - 256);
            }
        }
    }

    static boolean isBase(Path p) {
        String s = p.toString().replace('\\', '/');
        return s.contains("/net/java/dev/jna/") || s.contains("/io/netty/") || s.contains("/com/github/oshi/")
                || s.contains("/org/lwjgl/") || s.contains("/com/mojang/jtracy/");
    }

    static boolean isSlf4j(Path p) {
        return p.toString().replace('\\', '/').contains("/org/slf4j/slf4j-api/");
    }

    static List<URL> classpath(Path gameJar, List<Path> libraries, boolean base) throws IOException {
        List<URL> urls = new ArrayList<>();
        if (!base) {
            urls.add(gameJar.toUri().toURL());
        }
        for (Path p : libraries) {
            if (base ? isBase(p) || isSlf4j(p) : !isBase(p)) {
                urls.add(p.toUri().toURL());
            }
        }
        return urls;
    }

    static void teardown(ThreadGroup group, ClassLoader loader) {
        try {
            Class<?> holder = Class.forName("net.minecraft.server.network.EventLoopGroupHolder", false, loader);
            Class<?> execGroup = Class.forName("io.netty.util.concurrent.EventExecutorGroup", false, loader);
            Field groupField = holder.getDeclaredField("group");
            groupField.setAccessible(true);
            for (Field f : holder.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == holder) {
                    f.setAccessible(true);
                    Object g = groupField.get(f.get(null));
                    if (g != null) {
                        execGroup.getMethod("shutdownGracefully", long.class, long.class, TimeUnit.class)
                                .invoke(g, 0L, 0L, TimeUnit.SECONDS);
                    }
                }
            }
        } catch (Throwable t) {
            ERR.println("  netty teardown failed: " + t);
        }
        try {
            Field holderField = Thread.class.getDeclaredField("holder");
            holderField.setAccessible(true);
            Thread[] ts = new Thread[group.activeCount() + 8];
            int n = group.enumerate(ts);
            for (int k = 0; k < n; k++) {
                Object h = holderField.get(ts[k]);
                Field taskField = h.getClass().getDeclaredField("task");
                taskField.setAccessible(true);
                Object task = taskField.get(h);
                if (task != null && task.getClass().getName().equals("java.util.concurrent.ThreadPoolExecutor$Worker")) {
                    Field outer = task.getClass().getDeclaredField("this$0");
                    outer.setAccessible(true);
                    ((ThreadPoolExecutor) outer.get(task)).shutdownNow();
                }
            }
        } catch (Throwable t) {
            ERR.println("  executor teardown failed: " + t);
        }
    }

    static boolean serverThreadAlive(ThreadGroup g) {
        Thread[] ts = new Thread[g.activeCount() + 8];
        int n = g.enumerate(ts);
        for (int k = 0; k < n; k++) {
            if (ts[k].getName().equals("Server thread") || ts[k].getName().equals("boot")) {
                return true;
            }
        }
        return false;
    }

    static long usedHeapMb() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory()) >> 20;
    }

    public static void main(String[] args) throws Exception {
        int cycles = Integer.parseInt(args[0]);
        vellum.launch.ServerLayout.Layout layout = vellum.launch.ServerLayout.fromExtracted(Path.of(args[1]));
        run(cycles, false, layout.gameJar(), layout.libraries(), new String[]{"--nogui", "--port", "25599"});
    }

    static volatile int lastCode = Integer.MIN_VALUE;

    public static void run(int cycles, boolean untilStop, Path gameJar, List<Path> libraries, String[] serverArgs) throws Exception {
        List<URL> urls = ClientLoop.withHooks(classpath(gameJar, libraries, false), "gamehooks");
        URLClassLoader baseLoader = new URLClassLoader(ClientLoop.withHooks(classpath(gameJar, libraries, true), "basehooks").toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader());
        for (String probe : List.of("io.netty.channel.epoll.Epoll", "io.netty.channel.kqueue.KQueue", "io.netty.channel.uring.IoUring",
                "io.netty.util.concurrent.GlobalEventExecutor", "io.netty.util.concurrent.ImmediateEventExecutor",
                "io.netty.util.concurrent.ImmediateExecutor", "io.netty.util.ThreadDeathWatcher",
                "io.netty.util.internal.PlatformDependent", "io.netty.util.ResourceLeakDetector")) {
            try {
                Class.forName(probe, true, baseLoader);
            } catch (Throwable ignored) {
            }
        }
        System.setOut(new Tee(System.out));
        ClassLoadingMXBean cl = ManagementFactory.getClassLoadingMXBean();
        ERR.println("cycle,boot_ms,stop_ms,loaded,total_loaded,unloaded,heap_mb,threads_left,loader_freed,exit_code");
        for (int i = 1; i <= cycles; i++) {
            PrintStream out0 = System.out;
            PrintStream err0 = System.err;
            InputStream in0 = System.in;
            Thread.UncaughtExceptionHandler handler0 = Thread.getDefaultUncaughtExceptionHandler();
            ready = new CountDownLatch(1);
            exitCode = Integer.MIN_VALUE;
            PipedOutputStream stdinW = untilStop ? null : new PipedOutputStream();
            if (stdinW != null) {
                System.setIn(new PipedInputStream(stdinW));
            }
            GenLoader loader = new GenLoader(urls.toArray(URL[]::new), BootLoop.class.getClassLoader(), baseLoader);
            WeakReference<ClassLoader> ref = new WeakReference<>(loader);
            ThreadGroup group = new ThreadGroup("gen" + i);
            final List<URLClassLoader> modLoaders = new ArrayList<>();
            Thread boot = new Thread(group, () -> {
                try {
                    ClassLoader cur = Thread.currentThread().getContextClassLoader();
                    ModLoader.load(Path.of(System.getProperty("vellum.mods", "mods")), cur, List.of("main", "server"), modLoaders, ERR);
                    try {
                        Class.forName("net.minecraft.SharedConstants", true, cur)
                                .getField("DEBUG_VERBOSE_COMMAND_ERRORS").setBoolean(null, true);
                    } catch (Throwable ignored) {
                        ERR.println("could not enable verbose command errors");
                    }
                    Class.forName("net.minecraft.server.Main", true, cur).getMethod("main", String[].class)
                            .invoke(null, (Object) serverArgs);
                } catch (Throwable t) {
                    Throwable c = t.getCause() != null ? t.getCause() : t;
                    if (!(c instanceof ExitSignal)) {
                        c.printStackTrace();
                    }
                }
            }, "boot");
            boot.setContextClassLoader(loader);
            long t0 = System.nanoTime();
            HttpCache.generation = i;
            ERR.println("gen " + i + " start " + java.time.LocalTime.now());
            boot.start();
            while (!ready.await(200, TimeUnit.MILLISECONDS)) {
                if (exitCode != Integer.MIN_VALUE || !boot.isAlive() && group.activeCount() == 0) {
                    break;
                }
                if (!untilStop && (System.nanoTime() - t0) / 1_000_000 > 600_000) {
                    break;
                }
            }
            long bootMs = (System.nanoTime() - t0) / 1_000_000;
            if (ready.getCount() == 0 && !untilStop) {
                ERR.println("  " + loader.link.journal.summary(20).replace("\n", "\n  "));
                if (SHELLS.length > 0) {
                    ERR.println("  linked classes: " + loader.link.size() + ", " + vellum.link.LinkContext.timings());
                }
                if (System.getProperty("vellum.trial") != null) {
                    SwapTrial.run(loader);
                }
                if (System.getProperty("vellum.live.test") != null) {
                    LiveTest.run(loader);
                }
                if (System.getProperty("vellum.live.mixin.test") != null) {
                    LiveTest.runMixin(loader);
                }
                Thread.sleep(Long.getLong("vellum.hold", 2000L));
            }
            long t1 = System.nanoTime();
            if (ready.getCount() == 0 && !untilStop) {
                stdinW.write("stop\n".getBytes(StandardCharsets.UTF_8));
                stdinW.flush();
            }
            while (serverThreadAlive(group) && (untilStop || (System.nanoTime() - t1) / 1_000_000 < 30_000)) {
                Thread.sleep(100);
            }
            long stopMs = (System.nanoTime() - t1) / 1_000_000;
            if (serverThreadAlive(group)) {
                ERR.println("cycle " + i + ": server still running after stop, aborting");
                Runtime.getRuntime().halt(2);
            }
            if (stdinW != null) {
                stdinW.close();
            }
            teardown(group, loader);
            vellum.auto.Lifecycle.closeAll();
            runHooks();
            releaseExecutors();
            clearThreadLocals(loader);
            Thread.sleep(500);
            Thread[] left = new Thread[group.activeCount() + 8];
            int n = group.enumerate(left);
            for (int k = 0; k < n; k++) {
                ERR.println("  left: " + left[k].getName() + " daemon=" + left[k].isDaemon());
                left[k].interrupt();
            }
            Thread.sleep(1000);
            Thread[] alive = new Thread[group.activeCount() + 8];
            int after = group.enumerate(alive);
            for (int k = 0; k < after; k++) {
                ERR.println("  survived interrupt: " + alive[k].getName());
            }
            int code = exitCode;
            lastCode = code;
            System.setOut(out0);
            System.setErr(err0);
            System.setIn(in0);
            for (int k = 0; k < n; k++) {
                left[k].setContextClassLoader(BootLoop.class.getClassLoader());
            }
            for (var e : Thread.getAllStackTraces().entrySet()) {
                Thread t = e.getKey();
                boolean ctx = t.getContextClassLoader() == loader;
                boolean frames = false;
                for (StackTraceElement f : e.getValue()) {
                    String cn = f.getClassName();
                    if (cn.startsWith("net.minecraft.") || cn.startsWith("com.mojang.") || cn.startsWith("oshi.")) {
                        frames = true;
                    }
                }
                if (ctx || frames) {
                    ERR.println("  live: " + t.getName() + " ctx=" + ctx + " serverFrames=" + frames);
                }
                if (ctx) {
                    t.setContextClassLoader(BootLoop.class.getClassLoader());
                }
            }
            Thread.setDefaultUncaughtExceptionHandler(handler0);
            loader.close();
            ModLoader.closeAll(modLoaders);
            loader = null;
            boot = null;
            for (int g = 0; g < 10 && ref.get() != null; g++) {
                System.gc();
                Thread.sleep(200);
            }
            System.gc();
            ERR.println(i + "," + bootMs + "," + stopMs + "," + cl.getLoadedClassCount() + ","
                    + cl.getTotalLoadedClassCount() + "," + cl.getUnloadedClassCount() + "," + usedHeapMb() + ","
                    + n + "/" + after + "," + (ref.get() == null) + "," + (code == Integer.MIN_VALUE ? "none" : code));
            ERR.println("  loader: classes=" + CLS.getAndSet(0) + " kb=" + BYTES.getAndSet(0) / 1024
                    + " read_ms=" + READ_NS.getAndSet(0) / 1_000_000 + " rewrite_ms=" + REWRITE_NS.getAndSet(0) / 1_000_000
                    + " define_ms=" + DEFINE_NS.getAndSet(0) / 1_000_000);
            if (Integer.getInteger("vellum.dump", -1) == i) {
                Path f = Path.of("gen.hprof");
                Files.deleteIfExists(f);
                ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class).dumpHeap(f.toString(), true);
                ERR.println("heap dumped to " + f.toAbsolutePath());
            }
            if (ready.getCount() != 0) {
                ERR.println("server never reported Done, stopping the loop");
                break;
            }
        }
        ERR.println("finished");
        System.exit(untilStop && lastCode != Integer.MIN_VALUE ? lastCode : 0);
    }
}
