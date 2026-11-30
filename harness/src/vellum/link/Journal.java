package vellum.link;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class Journal {
    public enum Kind {
        REGISTRY, EVENT, KEYBIND
    }

    public record Entry(Kind kind, String owner, String detail) {
    }

    public record Plan(String mod, String action, List<String> reasons) {
    }

    public static final AtomicLong WALK_NS = new AtomicLong();

    final ConcurrentLinkedQueue<Entry> entries = new ConcurrentLinkedQueue<>();
    final Map<String, LongAdder> counts = new ConcurrentHashMap<>();
    final java.util.Set<String> keybinds = ConcurrentHashMap.newKeySet();

    public void record(Kind kind, String owner, String detail) {
        entries.add(new Entry(kind, owner, detail));
        counts.computeIfAbsent(owner + "|" + kind, k -> new LongAdder()).increment();
    }

    public long count(String owner, Kind kind) {
        LongAdder a = counts.get(owner + "|" + kind);
        return a == null ? 0 : a.sum();
    }

    public List<Entry> entriesOf(String owner) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.owner().equals(owner)) {
                out.add(e);
            }
        }
        return out;
    }

    public Map<String, long[]> byOwner() {
        Map<String, long[]> out = new TreeMap<>();
        for (var e : counts.entrySet()) {
            String[] p = e.getKey().split("\\|");
            out.computeIfAbsent(p[0], k -> new long[Kind.values().length])[Kind.valueOf(p[1]).ordinal()] += e.getValue().sum();
        }
        return out;
    }

    public Plan plan(String mod) {
        List<String> reasons = new ArrayList<>();
        long reg = count(mod, Kind.REGISTRY);
        long keys = count(mod, Kind.KEYBIND);
        if (reg > 0) {
            reasons.add(reg + " registry entries cannot be unregistered in-process");
        }
        if (keys > 0) {
            reasons.add(keys + " keybinds cannot be unregistered in-process");
        }
        return new Plan(mod, reasons.isEmpty() ? "live" : "reboot", reasons);
    }

    public String describe(String mod) {
        return count(mod, Kind.REGISTRY) + " registry entries, " + count(mod, Kind.EVENT) + " event listeners, " + count(mod, Kind.KEYBIND) + " keybinds";
    }

    public String summary(int limit) {
        StringBuilder sb = new StringBuilder();
        long total = entries.size();
        sb.append("journal: ").append(total).append(" entries");
        var rows = new ArrayList<>(byOwner().entrySet());
        rows.sort(Comparator.comparingLong((Map.Entry<String, long[]> e) -> -java.util.Arrays.stream(e.getValue()).sum()));
        int shown = 0;
        for (var r : rows) {
            if (shown++ >= limit) {
                sb.append("\n  ... ").append(rows.size() - limit).append(" more owners");
                break;
            }
            long[] c = r.getValue();
            sb.append("\n  ").append(r.getKey()).append(": registry ").append(c[0]).append(", events ").append(c[1]).append(", keybinds ")
                    .append(c[2]).append(" -> ").append(plan(r.getKey()).action());
        }
        return sb.toString();
    }

    public void write(java.nio.file.Path file) throws java.io.IOException {
        java.nio.file.Files.createDirectories(file.getParent());
        List<String> lines = new ArrayList<>();
        for (Entry e : entries) {
            lines.add(e.owner() + "\t" + e.kind() + "\t" + e.detail());
        }
        java.nio.file.Files.write(file, lines);
    }

    static String owner() {
        long t0 = System.nanoTime();
        try {
            return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(s -> {
                String library = null;
                for (var it = s.iterator(); it.hasNext(); ) {
                    ClassLoader cl = it.next().getDeclaringClass().getClassLoader();
                    if (cl instanceof ModOwned o && o.modId() != null) {
                        String id = o.modId();
                        if (!id.startsWith("fabric-")) {
                            return id;
                        }
                        if (library == null) {
                            library = id;
                        }
                    }
                }
                return library != null ? library : "minecraft";
            });
        } finally {
            WALK_NS.addAndGet(System.nanoTime() - t0);
        }
    }

    static Journal of(Object context) {
        return LinkContext.of(context.getClass().getClassLoader()).journal;
    }

    public static void registry(Object registry, Object key) {
        try {
            of(registry).record(Kind.REGISTRY, owner(), String.valueOf(key));
        } catch (Throwable ignored) {
        }
    }

    public static void event(Object event, Object listener) {
        try {
            Class<?>[] types = listener.getClass().getInterfaces();
            String detail = types.length > 0 ? types[0].getName() : listener.getClass().getName();
            of(listener).record(Kind.EVENT, owner(), detail);
        } catch (Throwable ignored) {
        }
    }

    public static void keybind(Object mapping) {
        try {
            String name = String.valueOf(mapping.getClass().getMethod("getName").invoke(mapping));
            Journal j = of(mapping);
            if (j.keybinds.add(name)) {
                j.record(Kind.KEYBIND, owner(), name);
            }
        } catch (Throwable ignored) {
        }
    }
}
