package vellum.installer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The parts of a 64-bit little-endian x86 ELF program the Prism injection needs. */
public final class ElfFile {
    static final int PT_LOAD = 1;
    static final int PT_NOTE = 4;
    static final int SHT_SYMTAB = 2;
    static final int SHT_RELA = 4;
    static final int SHT_DYNSYM = 11;
    static final long R_GLOB_DAT = 6;
    static final long R_JUMP_SLOT = 7;
    static final long R_RELATIVE = 8;

    record Segment(int index, int at, int type, long offset, long address, long fileSize, long memorySize) {
    }

    record Section(int type, long address, long offset, long size, int link) {
    }

    record Symbol(long address, long size) {
    }

    /** A RELATIVE relocation: the file position of its addend and the address it points to. */
    record Relative(int addendAt, long addend) {
    }

    final ByteBuffer data;
    final List<Segment> segments = new ArrayList<>();
    final List<Section> sections = new ArrayList<>();
    final Map<String, List<Symbol>> symbols = new HashMap<>();
    final Map<String, Long> slots = new HashMap<>();
    final List<Relative> relatives = new ArrayList<>();

    private ElfFile(byte[] bytes) {
        data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    public static boolean isElf(byte[] b) {
        return b.length > 64 && b[0] == 0x7f && b[1] == 'E' && b[2] == 'L' && b[3] == 'F';
    }

    static ElfFile parse(byte[] bytes) throws IOException {
        if (!isElf(bytes) || bytes[4] != 2 || bytes[5] != 1) {
            throw new IOException("not a 64-bit little-endian ELF program");
        }
        ElfFile f = new ElfFile(bytes);
        try {
            f.read();
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw new IOException("the ELF program is damaged", e);
        }
        return f;
    }

    private void read() throws IOException {
        if (data.getShort(18) != 62) {
            throw new IOException("not an x86-64 program");
        }
        int ph = at(data.getLong(32));
        for (int i = 0; i < data.getShort(56); i++) {
            int p = ph + i * 56;
            segments.add(new Segment(i, p, data.getInt(p), data.getLong(p + 8), data.getLong(p + 16), data.getLong(p + 32), data.getLong(p + 40)));
        }
        int sh = at(data.getLong(40));
        for (int i = 0; i < data.getShort(60); i++) {
            int s = sh + i * 64;
            sections.add(new Section(data.getInt(s + 4), data.getLong(s + 16), data.getLong(s + 24), data.getLong(s + 32), data.getInt(s + 40)));
        }
        for (Section s : sections) {
            if (s.type() == SHT_SYMTAB) {
                Section names = sections.get(s.link());
                for (long p = s.offset(); p + 24 <= s.offset() + s.size(); p += 24) {
                    long address = data.getLong(at(p) + 8);
                    if (address != 0) {
                        symbols.computeIfAbsent(string(names.offset() + data.getInt(at(p))), k -> new ArrayList<>())
                                .add(new Symbol(address, data.getLong(at(p) + 16)));
                    }
                }
            } else if (s.type() == SHT_RELA) {
                relocations(s);
            }
        }
    }

    private void relocations(Section s) {
        Section table = s.link() < sections.size() ? sections.get(s.link()) : null;
        for (long p = s.offset(); p + 24 <= s.offset() + s.size(); p += 24) {
            long slot = data.getLong(at(p));
            long info = data.getLong(at(p) + 8);
            long type = info & 0xffffffffL;
            if (type == R_RELATIVE) {
                relatives.add(new Relative(at(p) + 16, data.getLong(at(p) + 16)));
            } else if ((type == R_JUMP_SLOT || type == R_GLOB_DAT) && table != null && table.type() == SHT_DYNSYM) {
                long symbol = table.offset() + (info >>> 32) * 24;
                slots.put(string(sections.get(table.link()).offset() + data.getInt(at(symbol))), slot);
            }
        }
    }

    private static int at(long position) {
        return Math.toIntExact(position);
    }

    private String string(long position) {
        int from = at(position);
        int to = from;
        while (data.get(to) != 0) {
            to++;
        }
        return new String(data.array(), from, to - from, StandardCharsets.ISO_8859_1);
    }

    /** The file position of a loaded address. */
    int offsetOf(long address) throws IOException {
        for (Segment s : segments) {
            if (s.type() == PT_LOAD && address >= s.address() && address < s.address() + s.fileSize()) {
                return at(s.offset() + address - s.address());
            }
        }
        throw new IOException("address 0x" + Long.toHexString(address) + " is not in the file");
    }

    Symbol symbol(String name) throws IOException {
        List<Symbol> found = symbols.get(name);
        if (found == null || found.stream().map(Symbol::address).distinct().count() != 1) {
            throw new IOException("the function " + name + " was not found");
        }
        return found.get(0);
    }

    long slot(String name) throws IOException {
        Long slot = slots.get(name);
        if (slot == null) {
            throw new IOException("the library function " + name + " is not used by this program");
        }
        return slot;
    }
}
