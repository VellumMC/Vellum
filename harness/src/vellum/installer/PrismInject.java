package vellum.installer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Adds Vellum to a Linux Prism program as its own mod loader, next to the ones it has: a page in the Install Loader
 * dialog, and an entry in the loader table that makes mod search treat a Vellum instance like a Fabric one.
 * New code and data go in two segments appended to the file; two call sites are pointed at the code.
 */
public final class PrismInject {
    static final String MARKER = "vellum-loader-injected-1";
    static final String ICON = "loadermods";
    static final String NAME = "Vellum";
    static final List<String> CONFLICTS = List.of("net.neoforged", "net.minecraftforge", "net.fabricmc.fabric-loader",
            "org.quiltmc.quilt-loader", "com.mumfrey.liteloader");
    static final int FABRIC = 1 << 4;

    static final String GET_PAGES = "_ZN19InstallLoaderDialog8getPagesEv";
    static final String GET_PAGES_THUNK = "_ZThn40_N19InstallLoaderDialog8getPagesEv";
    static final String PAGE = "_ZN17InstallLoaderPageC1ERK7QStringS2_S2_RK7VersionP11PackProfile";
    static final String APPEND = "_ZN5QListIP8BasePageE11emplaceBackIJRS1_EEES4_DpOT_";
    static final String TABLE = "_ZN9Component16KNOWN_MODLOADERSE";
    static final String INIT = "_Z41__static_initialization_and_destruction_0v";
    static final String NEW = "_Znwm";
    static final String REBALANCE = "_ZSt29_Rb_tree_insert_and_rebalancebPSt18_Rb_tree_node_baseS0_RS_";

    private static final int PAGE_SIZE = 0x1000;
    private static final int PAGE_OBJECT = 0x120;
    private static final int PAGE_BASE = 0x90;
    private static final int NODE_SIZE = 0x58;

    /** Where everything the new code touches is in one particular build. */
    record Plan(ElfFile elf, long getPages, int thunkJump, long thunkNext, long page, long append, long table, long newSlot,
            long rebalanceSlot, long init, int initCall, long initNext, List<ElfFile.Relative> vtables, List<ElfFile.Segment> notes) {
    }

    private PrismInject() {
    }

    public static boolean injected(byte[] data) {
        byte[] m = MARKER.getBytes(StandardCharsets.US_ASCII);
        for (int i = data.length - m.length; i >= 0 && i >= data.length - 4 * PAGE_SIZE; i--) {
            int j = 0;
            while (j < m.length && data[i + j] == m[j]) {
                j++;
            }
            if (j == m.length) {
                return true;
            }
        }
        return false;
    }

    /** Fails, naming the first thing that differs, unless this is a build whose layout is the one the code expects. */
    static Plan plan(byte[] data) throws IOException {
        if (injected(data)) {
            throw new IOException("Vellum is already in this program");
        }
        ElfFile elf = ElfFile.parse(data);
        ElfFile.Symbol pages = elf.symbol(GET_PAGES);
        ElfFile.Symbol thunk = elf.symbol(GET_PAGES_THUNK);
        ElfFile.Symbol table = elf.symbol(TABLE);
        int body = elf.offsetOf(pages.address());
        // The dialog allocates a 0x120 byte page, hands it the profile at +0x30 and lists it by its base at +0x90.
        require(contains(data, body, pages.size(), "bf20010000"), "the size of a loader page");
        require(contains(data, body, pages.size(), "480590000000"), "the layout of a loader page");
        require(contains(data, body, pages.size(), "488b5d30"), "where the dialog keeps the profile");
        int t = elf.offsetOf(thunk.address());
        require(contains(data, t, 9, "f30f1efa4883ee28e9") && thunk.address() + 13 + elf.data.getInt(t + 9) == pages.address(),
                "the second entry to the page list");

        long init = 0;
        for (var e : elf.symbols.entrySet()) {
            if (!e.getKey().startsWith(INIT) || e.getKey().endsWith(".cold")) {
                continue;
            }
            for (ElfFile.Symbol s : e.getValue()) {
                int from = elf.offsetOf(s.address());
                for (int i = from; i + 11 <= from + s.size(); i++) {
                    if (data[i] == 0x48 && data[i + 1] == (byte) 0xc7 && data[i + 2] == 0x05
                            && s.address() + (i - from) + 11 + elf.data.getInt(i + 3) == table.address()) {
                        require(init == 0 || init == s.address(), "a single set-up function for the loader table");
                        require(contains(data, from, s.size(), "bf58000000") && contains(data, from, s.size(), "bf38000000"),
                                "the layout of the loader table");
                        init = s.address();
                    }
                }
            }
        }
        require(init != 0, "the set-up function of the loader table");
        int call = 0;
        long callNext = 0;
        for (ElfFile.Segment s : elf.segments) {
            if (s.type() != ElfFile.PT_LOAD) {
                continue;
            }
            for (long i = s.offset(); i + 5 <= s.offset() + s.fileSize(); i++) {
                int at = (int) i;
                long next = s.address() + (i - s.offset()) + 5;
                if (data[at] == (byte) 0xe8 && next + elf.data.getInt(at + 1) == init) {
                    require(call == 0, "a single call that sets up the loader table");
                    call = at;
                    callNext = next;
                }
            }
        }
        require(call != 0, "the call that sets up the loader table");
        List<ElfFile.Relative> vtables = elf.relatives.stream().filter(r -> r.addend() == pages.address()).toList();
        require(!vtables.isEmpty(), "the dialog's function table");

        int lastLoad = -1;
        for (ElfFile.Segment s : elf.segments) {
            if (s.type() == ElfFile.PT_LOAD) {
                lastLoad = s.index();
            }
        }
        int after = lastLoad;
        List<ElfFile.Segment> notes = elf.segments.stream().filter(s -> s.type() == ElfFile.PT_NOTE && s.index() > after).toList();
        require(notes.size() >= 2, "two spare program headers");
        return new Plan(elf, pages.address(), t + 9, thunk.address() + 13, elf.symbol(PAGE).address(), elf.symbol(APPEND).address(),
                table.address(), elf.slot(NEW), elf.slot(REBALANCE), init, call + 1, callNext, vtables, notes.subList(0, 2));
    }

    private static void require(boolean ok, String what) throws IOException {
        if (!ok) {
            throw new IOException("this Prism build differs from the supported one: " + what + " was not as expected");
        }
    }

    private static boolean contains(byte[] data, int from, long length, String hex) {
        byte[] want = new X86(0).raw(hex).bytes();
        for (long i = from; i + want.length <= from + length && i + want.length <= data.length; i++) {
            int j = 0;
            while (j < want.length && data[(int) i + j] == want[j]) {
                j++;
            }
            if (j == want.length) {
                return true;
            }
        }
        return false;
    }

    /** The writable segment: text, then QStrings that point at it, which Qt never frees because they own nothing. */
    private static final class Data {
        final long base;
        final ByteBuffer bytes = ByteBuffer.allocate(PAGE_SIZE).order(ByteOrder.LITTLE_ENDIAN);

        Data(long base) {
            this.base = base;
        }

        long reserve(int size) {
            bytes.position((bytes.position() + 7) & ~7);
            long at = base + bytes.position();
            bytes.position(bytes.position() + size);
            return at;
        }

        long text(String s) {
            byte[] wide = (s + "\0").getBytes(StandardCharsets.UTF_16LE);
            long at = reserve(wide.length);
            bytes.put((int) (at - base), wide);
            return at;
        }

        long string(int length) {
            long at = reserve(24);
            bytes.putLong((int) (at - base) + 16, length);
            return at;
        }
    }

    public static byte[] apply(byte[] original) throws IOException {
        Plan p = plan(original);
        long end = 0;
        for (ElfFile.Segment s : p.elf().segments) {
            if (s.type() == ElfFile.PT_LOAD) {
                end = Math.max(end, s.address() + s.memorySize());
            }
        }
        long codeAt = align(end) + PAGE_SIZE;
        long dataAt = codeAt + PAGE_SIZE;
        int codeOffset = (int) align(original.length);
        int dataOffset = codeOffset + PAGE_SIZE;

        Data d = new Data(dataAt);
        List<String> texts = new ArrayList<>(List.of(PrismPatchSet.SITE_UID, ICON, NAME));
        texts.addAll(CONFLICTS);
        long[] text = new long[texts.size()];
        for (int i = 0; i < text.length; i++) {
            text[i] = d.text(texts.get(i));
        }
        long uid = d.string(texts.get(0).length());
        long icon = d.string(texts.get(1).length());
        long name = d.string(texts.get(2).length());
        long conflicts = d.reserve(24 * CONFLICTS.size());
        for (int i = 0; i < CONFLICTS.size(); i++) {
            d.bytes.putLong((int) (conflicts - dataAt) + i * 24 + 16, CONFLICTS.get(i).length());
        }
        long version = d.reserve(64);
        long slot = d.reserve(8);

        X86 c = new X86(codeAt);
        long tableCode = c.here();
        c.raw(X86.ENDBR64, X86.PUSH_RBX).call(p.init());
        for (int i = 0; i < CONFLICTS.size(); i++) {
            c.leaRax(text[3 + i]).storeRax(conflicts + i * 24L + 8);
        }
        c.raw("bf").int32(NODE_SIZE).callThrough(p.newSlot());
        c.raw("4889c3");                                       // mov rbx, rax
        c.raw("48c74320").int32(0);                            // the key: owns nothing,
        c.leaRax(text[0]).raw("48894328");                     // points at the uid,
        c.raw("48c74330").int32(texts.get(0).length());        // and its length
        c.raw("48c74338").int32(FABRIC);                       // the loader type
        c.raw("48c74340").int32(0);                            // the conflicting loaders
        c.leaRax(conflicts).raw("48894348");
        c.raw("48c74350").int32(CONFLICTS.size());
        X86 insert = new X86(0).raw("bf").int32(1).raw("4889de", "488b5020", "488d4810");
        // "/" sorts before every other uid, so the node always goes left of the current first one.
        byte[] head = insert.bytes();
        int callLength = 6;
        int reload = 7;
        int count = 4;
        c.loadRax(p.table()).raw("4885c0", "74").raw(String.format("%02x", head.length + callLength + reload + count));
        for (byte b : head) {
            c.raw(String.format("%02x", b & 0xff));
        }
        c.callThrough(p.rebalanceSlot()).loadRax(p.table()).raw("48ff4030");
        c.raw(X86.POP_RBX, X86.RET);

        while ((c.here() & 15) != 0) {
            c.raw("cc");
        }
        long pagesCode = c.here();
        c.raw(X86.ENDBR64, X86.PUSH_RBX, X86.PUSH_R12, X86.PUSH_R13);
        c.raw("4889fb", "4989f4");                             // mov rbx, rdi (the list); mov r12, rsi (the dialog)
        c.call(p.getPages());
        c.leaRax(text[0]).storeRax(uid + 8);
        c.leaRax(text[1]).storeRax(icon + 8);
        c.leaRax(text[2]).storeRax(name + 8);
        c.raw("bf").int32(PAGE_OBJECT).callThrough(p.newSlot());
        c.raw("4989c5", "4889c7");                             // mov r13, rax; mov rdi, rax
        c.leaRsi(uid).leaRdx(icon).leaRcx(name).leaR8(version);
        c.raw("4d8b4c2430");                                   // mov r9, [r12+0x30]
        c.call(p.page());
        c.raw("498d85").int32(PAGE_BASE).storeRax(slot);       // lea rax, [r13+0x90]
        c.raw("4889df").leaRsi(slot).call(p.append());
        c.raw("4889d8", X86.POP_R13, X86.POP_R12, X86.POP_RBX, X86.RET);

        byte[] code = c.bytes();
        require(code.length <= PAGE_SIZE, "the size of the added code");
        byte[] out = java.util.Arrays.copyOf(original, dataOffset + PAGE_SIZE);
        System.arraycopy(code, 0, out, codeOffset, code.length);
        System.arraycopy(d.bytes.array(), 0, out, dataOffset, PAGE_SIZE);
        byte[] marker = MARKER.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(marker, 0, out, out.length - marker.length - 1, marker.length);

        ByteBuffer b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
        segment(b, p.notes().get(0).at(), 5, codeOffset, codeAt);
        segment(b, p.notes().get(1).at(), 6, dataOffset, dataAt);
        b.putInt(p.initCall(), Math.toIntExact(tableCode - p.initNext()));
        b.putInt(p.thunkJump(), Math.toIntExact(pagesCode - p.thunkNext()));
        for (ElfFile.Relative r : p.vtables()) {
            b.putLong(r.addendAt(), pagesCode);
        }
        return out;
    }

    private static void segment(ByteBuffer b, int at, int flags, long offset, long address) {
        b.putInt(at, ElfFile.PT_LOAD);
        b.putInt(at + 4, flags);
        b.putLong(at + 8, offset);
        b.putLong(at + 16, address);
        b.putLong(at + 24, address);
        b.putLong(at + 32, PAGE_SIZE);
        b.putLong(at + 40, PAGE_SIZE);
        b.putLong(at + 48, PAGE_SIZE);
    }

    private static long align(long value) {
        return (value + PAGE_SIZE - 1) & -PAGE_SIZE;
    }
}
