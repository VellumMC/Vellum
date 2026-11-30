import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HprofRoots {
    static final class LongMap {
        long[] keys = new long[1 << 20];
        long[] vals = new long[1 << 20];
        int size;

        int slot(long k, long[] ks) {
            int m = ks.length - 1;
            int h = (int) ((k * 0x9E3779B97F4A7C15L) >>> 32) & m;
            while (ks[h] != 0 && ks[h] != k) {
                h = (h + 1) & m;
            }
            return h;
        }

        void put(long k, long v) {
            if (size * 2 > keys.length) {
                long[] ok = keys;
                long[] ov = vals;
                keys = new long[ok.length * 2];
                vals = new long[ok.length * 2];
                size = 0;
                for (int i = 0; i < ok.length; i++) {
                    if (ok[i] != 0) {
                        put(ok[i], ov[i]);
                    }
                }
            }
            int h = slot(k, keys);
            if (keys[h] == 0) {
                keys[h] = k;
                size++;
            }
            vals[h] = v;
        }

        long get(long k, long dflt) {
            int h = slot(k, keys);
            return keys[h] == k ? vals[h] : dflt;
        }

        boolean has(long k) {
            return keys[slot(k, keys)] == k;
        }
    }

    static final class ClassInfo {
        long sup;
        long loader;
        long[] statics;
        long[] staticNames;
        long[] fieldNames;
        byte[] fieldTypes;
    }

    static ByteBuffer b;
    static int idSize;
    static final LongMap objOff = new LongMap();
    static final Map<Long, ClassInfo> classes = new HashMap<>();
    static final Map<Long, long[]> strings = new HashMap<>();
    static final Map<Long, Long> classNames = new HashMap<>();
    static final List<Long> roots = new ArrayList<>();
    static final LongMap rootKind = new LongMap();

    static long id(int pos) {
        return idSize == 8 ? b.getLong(pos) : (b.getInt(pos) & 0xffffffffL);
    }

    static int typeSize(int t) {
        return switch (t) {
            case 2 -> idSize;
            case 4, 8 -> 1;
            case 5, 9 -> 2;
            case 6, 10 -> 4;
            case 7, 11 -> 8;
            default -> throw new IllegalStateException("type " + t);
        };
    }

    static String str(long sid) {
        long[] s = strings.get(sid);
        if (s == null) {
            return "?" + sid;
        }
        byte[] out = new byte[(int) s[1]];
        b.get((int) s[0], out);
        return new String(out, StandardCharsets.UTF_8);
    }

    static String className(long cid) {
        Long n = classNames.get(cid);
        return n == null ? "?class" + cid : str(n).replace('/', '.');
    }

    static void scanSegment(int start, int end) {
        int q = start;
        while (q < end) {
            int st = b.get(q) & 0xff;
            int o = q + 1;
            switch (st) {
                case 0xFF, 0x05, 0x07 -> {
                    roots.add(id(o));
                    rootKind.put(id(o), st + 1);
                    q = o + idSize;
                }
                case 0x01 -> {
                    roots.add(id(o));
                    rootKind.put(id(o), st + 1);
                    q = o + idSize * 2;
                }
                case 0x02, 0x03, 0x08 -> {
                    roots.add(id(o));
                    rootKind.put(id(o), st + 1);
                    q = o + idSize + 8;
                }
                case 0x04, 0x06 -> {
                    roots.add(id(o));
                    rootKind.put(id(o), st + 1);
                    q = o + idSize + 4;
                }
                case 0x20 -> {
                    long cid = id(o);
                    int r = o + idSize + 4;
                    ClassInfo ci = new ClassInfo();
                    ci.sup = id(r);
                    ci.loader = id(r + idSize);
                    r += idSize * 6 + 4;
                    int cp = b.getShort(r) & 0xffff;
                    r += 2;
                    for (int i = 0; i < cp; i++) {
                        r += 2;
                        int t = b.get(r) & 0xff;
                        r += 1 + typeSize(t);
                    }
                    int sc = b.getShort(r) & 0xffff;
                    r += 2;
                    List<long[]> st2 = new ArrayList<>();
                    for (int i = 0; i < sc; i++) {
                        long nm = id(r);
                        r += idSize;
                        int t = b.get(r) & 0xff;
                        r++;
                        if (t == 2) {
                            st2.add(new long[]{nm, id(r)});
                        }
                        r += typeSize(t);
                    }
                    ci.statics = new long[st2.size()];
                    ci.staticNames = new long[st2.size()];
                    for (int i = 0; i < st2.size(); i++) {
                        ci.staticNames[i] = st2.get(i)[0];
                        ci.statics[i] = st2.get(i)[1];
                    }
                    int fc = b.getShort(r) & 0xffff;
                    r += 2;
                    ci.fieldNames = new long[fc];
                    ci.fieldTypes = new byte[fc];
                    for (int i = 0; i < fc; i++) {
                        ci.fieldNames[i] = id(r);
                        r += idSize;
                        ci.fieldTypes[i] = b.get(r);
                        r++;
                    }
                    classes.put(cid, ci);
                    objOff.put(cid, q);
                    q = r;
                }
                case 0x21 -> {
                    objOff.put(id(o), q);
                    int n = b.getInt(o + idSize + 4 + idSize);
                    q = o + idSize + 4 + idSize + 4 + n;
                }
                case 0x22 -> {
                    objOff.put(id(o), q);
                    int n = b.getInt(o + idSize + 4);
                    q = o + idSize + 8 + idSize + n * idSize;
                }
                case 0x23 -> {
                    objOff.put(id(o), q);
                    int n = b.getInt(o + idSize + 4);
                    int t = b.get(o + idSize + 8) & 0xff;
                    q = o + idSize + 9 + n * typeSize(t);
                }
                default -> throw new IllegalStateException("subtag " + st + " at " + q);
            }
        }
    }

    interface Sink {
        void ref(long child, String label);
    }

    static void refs(long self, Sink sink) {
        int q = (int) objOff.get(self, -1);
        if (q < 0) {
            return;
        }
        int st = b.get(q) & 0xff;
        int o = q + 1;
        if (st == 0x20) {
            ClassInfo ci = classes.get(self);
            if (ci.sup != 0) {
                sink.ref(ci.sup, "<super>");
            }
            if (ci.loader != 0) {
                sink.ref(ci.loader, "<loader>");
            }
            for (int i = 0; i < ci.statics.length; i++) {
                if (ci.statics[i] != 0) {
                    sink.ref(ci.statics[i], "static " + str(ci.staticNames[i]));
                }
            }
        } else if (st == 0x21) {
            long cls = id(o + idSize + 4);
            sink.ref(cls, "<class>");
            int pos = o + idSize + 4 + idSize + 4;
            for (ClassInfo ci = classes.get(cls); ci != null; ci = classes.get(ci.sup)) {
                for (int i = 0; i < ci.fieldTypes.length; i++) {
                    int t = ci.fieldTypes[i];
                    if (t == 2) {
                        long c = id(pos);
                        String nm = str(ci.fieldNames[i]);
                        if (c != 0 && (!nm.equals("referent") || Boolean.getBoolean("roots.referents"))) {
                            sink.ref(c, "." + nm);
                        }
                    }
                    pos += typeSize(t);
                }
                if (ci.sup == 0) {
                    break;
                }
            }
        } else if (st == 0x22) {
            int n = b.getInt(o + idSize + 4);
            sink.ref(id(o + idSize + 8), "<class>");
            int pos = o + idSize + 8 + idSize;
            for (int i = 0; i < n; i++) {
                long c = id(pos + i * idSize);
                if (c != 0) {
                    sink.ref(c, "[" + i + "]");
                }
            }
        }
    }

    static String describe(long node) {
        int q = (int) objOff.get(node, -1);
        if (q < 0) {
            return "?" + node;
        }
        int st = b.get(q) & 0xff;
        int o = q + 1;
        if (st == 0x20) {
            return "Class " + className(node);
        }
        if (st == 0x21) {
            return className(id(o + idSize + 4));
        }
        if (st == 0x22) {
            return className(id(o + idSize + 8));
        }
        return "primArray";
    }

    public static void main(String[] args) throws IOException {
        String target = args.length > 1 ? args[1] : "BootLoop$GenLoader";
        int limit = args.length > 2 ? Integer.parseInt(args[2]) : 3;
        try (FileChannel ch = FileChannel.open(Path.of(args[0]), StandardOpenOption.READ)) {
            b = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size());
            int p = 0;
            while (b.get(p) != 0) {
                p++;
            }
            p++;
            idSize = b.getInt(p);
            p += 12;
            int size = (int) ch.size();
            while (p < size) {
                int tag = b.get(p) & 0xff;
                int len = b.getInt(p + 5);
                int body = p + 9;
                if (tag == 1) {
                    strings.put(id(body), new long[]{body + idSize, len - idSize});
                } else if (tag == 2) {
                    classNames.put(id(body + 4), id(body + 4 + idSize + 4));
                } else if (tag == 0x0C || tag == 0x1C) {
                    scanSegment(body, body + len);
                }
                p = body + len;
            }
            System.out.println("objects=" + objOff.size + " roots=" + roots.size() + " classes=" + classes.size());
            long targetClass = 0;
            for (Map.Entry<Long, Long> e : classNames.entrySet()) {
                if (className(e.getKey()).equals(target)) {
                    targetClass = e.getKey();
                }
            }
            LongMap parent = new LongMap();
            LongMap label = new LongMap();
            long[] queue = new long[objOff.size + roots.size() + 16];
            int head = 0;
            int tail = 0;
            java.util.Set<String> skip = java.util.Set.of(System.getProperty("roots.skip", "").split(","));
            for (long r : roots) {
                if (skip.contains(Long.toString(rootKind.get(r, 1) - 1))
                        || skip.contains(describe(r).replace("Class ", ""))) {
                    continue;
                }
                if (!parent.has(r) && objOff.has(r)) {
                    parent.put(r, -1);
                    queue[tail++] = r;
                }
            }
            final long tc = targetClass;
            java.util.Set<String> stop = java.util.Set.of(System.getProperty("roots.stop", "").split(","));
            int found = 0;
            while (head < tail && found < limit) {
                long cur = queue[head++];
                int q = (int) objOff.get(cur, -1);
                if ((b.get(q) & 0xff) == 0x21 && id(q + 1 + idSize + 4) == tc) {
                    found++;
                    System.out.println("== path " + found);
                    List<Long> chain = new ArrayList<>();
                    for (long n = cur; n != -1; n = parent.get(n, -1)) {
                        chain.add(n);
                    }
                    for (int i = chain.size() - 1; i >= 0; i--) {
                        long n = chain.get(i);
                        String edge = "";
                        if (i < chain.size() - 1) {
                            long par = chain.get(i + 1);
                            final String[] out = {"?"};
                            final long want = n;
                            refs(par, (c, l) -> {
                                if (c == want && out[0].equals("?")) {
                                    out[0] = l;
                                }
                            });
                            edge = out[0] + " -> ";
                        }
                        String kind = i == chain.size() - 1 ? " [root 0x" + Long.toHexString(rootKind.get(n, 1) - 1) + "]" : "";
                        System.out.println("  " + edge + describe(n) + kind);
                    }
                }
                if (stop.contains(describe(cur))) {
                    continue;
                }
                final long curF = cur;
                final int[] tl = {tail};
                final long[] qq = queue;
                refs(cur, (c, l) -> {
                    if (!parent.has(c) && objOff.has(c)) {
                        parent.put(c, curF);
                        qq[tl[0]++] = c;
                    }
                });
                tail = tl[0];
            }
            if (found == 0) {
                System.out.println("no reachable " + target + " (targetClass=" + tc + ")");
            }
        }
    }
}
