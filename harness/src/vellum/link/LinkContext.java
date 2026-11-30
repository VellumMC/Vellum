package vellum.link;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.MutableCallSite;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LinkContext {
    public record SwapResult(String className, List<String> swapped, String problem) {
        public boolean ok() {
            return problem == null;
        }

        public boolean structural() {
            return problem != null && problem.startsWith("structure");
        }
    }

    static final class ClassLink {
        final String name;
        final ClassLoader loader;
        byte[] model;
        Map<String, String> fingerprints;
        String structure;
        Set<String> bridges;
        Map<String, String> pending;
        MethodHandles.Lookup lookup;
        int generation;
        Class<?> base;
        final Map<String, Class<?>> implOf = new HashMap<>();
        final Map<String, MutableCallSite> sites = new LinkedHashMap<>();
        final Map<String, String> names = new HashMap<>();

        ClassLink(String name, ClassLoader loader, byte[] model) {
            this.name = name;
            this.loader = loader;
            this.model = model;
            this.structure = Shells.structure(model);
        }
    }

    public static final java.util.concurrent.atomic.AtomicLong SHELL_NS = new java.util.concurrent.atomic.AtomicLong();
    public static final java.util.concurrent.atomic.AtomicLong IMPL_NS = new java.util.concurrent.atomic.AtomicLong();
    public static final java.util.concurrent.atomic.AtomicLong DEFINE_NS = new java.util.concurrent.atomic.AtomicLong();
    public static final java.util.concurrent.atomic.AtomicLong IMPLS = new java.util.concurrent.atomic.AtomicLong();

    public static String timings() {
        return "shell " + SHELL_NS.get() / 1_000_000 + " ms, impl gen " + IMPL_NS.get() / 1_000_000 + " ms, impl define "
                + DEFINE_NS.get() / 1_000_000 + " ms, impls " + IMPLS.get();
    }

    final Map<String, ClassLink> classes = new java.util.concurrent.ConcurrentHashMap<>();
    public volatile ClassLoader fallback;
    public final Journal journal = new Journal();
    final Map<ClassLoader, Shells.Hierarchy> hierarchies = new java.util.concurrent.ConcurrentHashMap<>();

    Shells.Hierarchy hierarchy(ClassLoader loader) {
        return hierarchies.computeIfAbsent(loader, l -> new Shells.Hierarchy(l, fallback));
    }

    public static LinkContext of(ClassLoader loader) {
        for (ClassLoader c = loader; c != null; c = c.getParent()) {
            if (c instanceof LinkOwner o) {
                return o.linkContext();
            }
        }
        throw new IllegalStateException("no link owner for " + loader);
    }

    public byte[] shell(String className, byte[] bytes, ClassLoader loader) {
        long t0 = System.nanoTime();
        byte[] shell = Shells.shell(bytes, hierarchy(loader));
        SHELL_NS.addAndGet(System.nanoTime() - t0);
        if (shell != null) {
            classes.put(className, new ClassLink(className, loader, bytes));
        }
        return shell;
    }

    public void adopt(String className, byte[] model, ClassLoader loader) {
        classes.put(className, new ClassLink(className, loader, model));
    }

    public byte[] model(String className) {
        ClassLink cl = classes.get(className);
        return cl == null ? null : cl.model;
    }

    public ClassLoader loaderOf(String className) {
        ClassLink cl = classes.get(className);
        return cl == null ? null : cl.loader;
    }

    public int size() {
        return classes.size();
    }

    public boolean linked(String className) {
        return classes.containsKey(className);
    }

    String hiddenName(ClassLink cl) {
        return cl.name.replace('.', '/') + "$$Link" + (cl.generation++);
    }

    synchronized MutableCallSite bind(MethodHandles.Lookup caller, String name, MethodType type, String key) throws Throwable {
        ClassLink cl = classes.get(caller.lookupClass().getName());
        if (cl == null) {
            throw new IllegalStateException("class is not linked: " + caller.lookupClass().getName());
        }
        cl.lookup = caller;
        Class<?> impl = cl.implOf.get(key);
        if (impl == null) {
            if (cl.base == null) {
                cl.base = define(cl, cl.model, null);
            }
            impl = cl.base;
        }
        MutableCallSite site = new MutableCallSite(type);
        site.setTarget(caller.findStatic(impl, name, type));
        cl.sites.put(key, site);
        cl.names.put(key, name);
        return site;
    }

    Class<?> define(ClassLink cl, byte[] model, Set<String> keys) throws Exception {
        long t0 = System.nanoTime();
        byte[] impl = Shells.impl(model, hierarchy(cl.loader), hiddenName(cl), keys);
        long t1 = System.nanoTime();
        Class<?> c = cl.lookup.defineHiddenClass(impl, true, MethodHandles.Lookup.ClassOption.NESTMATE).lookupClass();
        IMPL_NS.addAndGet(t1 - t0);
        DEFINE_NS.addAndGet(System.nanoTime() - t1);
        IMPLS.incrementAndGet();
        return c;
    }

    public boolean linkedClass(String className) {
        return classes.containsKey(className);
    }

    SwapResult prepare(String className, byte[] newBytes, Set<String> changedOut) {
        ClassLink cl = classes.get(className);
        if (cl == null) {
            return new SwapResult(className, List.of(), "not linked");
        }
        if (!Shells.structure(newBytes).equals(cl.structure)) {
            return new SwapResult(className, List.of(), "structure changed");
        }
        if (cl.bridges == null) {
            cl.bridges = Shells.bridges(cl.model, hierarchy(cl.loader));
        }
        if (!cl.bridges.containsAll(Shells.bridges(newBytes, hierarchy(cl.loader)))) {
            return new SwapResult(className, List.of(), "structure: new accessor or super call needed");
        }
        if (cl.fingerprints == null) {
            cl.fingerprints = Shells.fingerprints(cl.model, hierarchy(cl.loader));
        }
        Map<String, String> next = Shells.fingerprints(newBytes, hierarchy(cl.loader));
        for (var e : next.entrySet()) {
            if (!e.getValue().equals(cl.fingerprints.get(e.getKey()))) {
                changedOut.add(e.getKey());
            }
        }
        cl.pending = next;
        return new SwapResult(className, new ArrayList<>(changedOut), null);
    }

    public synchronized SwapResult check(String className, byte[] newBytes) {
        return prepare(className, newBytes, new LinkedHashSet<>());
    }

    public synchronized SwapResult swap(String className, byte[] newBytes) {
        Set<String> changed = new LinkedHashSet<>();
        SwapResult checked = prepare(className, newBytes, changed);
        if (!checked.ok()) {
            return checked;
        }
        ClassLink cl = classes.get(className);
        Map<String, String> next = cl.pending;
        if (changed.isEmpty()) {
            return new SwapResult(className, List.of(), null);
        }
        if (cl.lookup == null) {
            cl.model = newBytes;
            cl.fingerprints = next;
            cl.base = null;
            cl.implOf.clear();
            return new SwapResult(className, new ArrayList<>(changed), null);
        }
        try {
            Class<?> impl = define(cl, newBytes, changed);
            List<MutableCallSite> touched = new ArrayList<>();
            for (String key : changed) {
                cl.implOf.put(key, impl);
                MutableCallSite site = cl.sites.get(key);
                if (site != null) {
                    String name = cl.names.get(key);
                    MethodType type = site.type();
                    MethodHandle mh = cl.lookup.findStatic(impl, name, type);
                    site.setTarget(mh);
                    touched.add(site);
                }
            }
            MutableCallSite.syncAll(touched.toArray(new MutableCallSite[0]));
            cl.model = newBytes;
            cl.fingerprints = next;
            return new SwapResult(className, new ArrayList<>(changed), null);
        } catch (Throwable t) {
            return new SwapResult(className, List.of(), "rejected: " + t);
        }
    }
}
