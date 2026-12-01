package vellum.installer;

import java.io.ByteArrayOutputStream;

/** Just enough of an x86-64 assembler for the Prism injection. Addresses are the ones the code runs at. */
final class X86 {
    static final String ENDBR64 = "f30f1efa";
    static final String PUSH_RBX = "53";
    static final String PUSH_R12 = "4154";
    static final String PUSH_R13 = "4155";
    static final String POP_RBX = "5b";
    static final String POP_R12 = "415c";
    static final String POP_R13 = "415d";
    static final String RET = "c3";

    private final long base;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    X86(long base) {
        this.base = base;
    }

    long here() {
        return base + out.size();
    }

    byte[] bytes() {
        return out.toByteArray();
    }

    X86 raw(String... hex) {
        for (String h : hex) {
            for (int i = 0; i < h.length(); i += 2) {
                out.write(Integer.parseInt(h.substring(i, i + 2), 16));
            }
        }
        return this;
    }

    X86 int32(long value) {
        if (value != (int) value) {
            throw new IllegalStateException("value does not fit in 32 bits: " + value);
        }
        for (int i = 0; i < 32; i += 8) {
            out.write((int) (value >>> i) & 0xff);
        }
        return this;
    }

    private X86 relative(String opcode, long target) {
        raw(opcode);
        return int32(target - (here() + 4));
    }

    X86 call(long target) {
        return relative("e8", target);
    }

    X86 callThrough(long slot) {
        return relative("ff15", slot);
    }

    X86 leaRax(long address) {
        return relative("488d05", address);
    }

    X86 leaRcx(long address) {
        return relative("488d0d", address);
    }

    X86 leaRdx(long address) {
        return relative("488d15", address);
    }

    X86 leaRsi(long address) {
        return relative("488d35", address);
    }

    X86 leaR8(long address) {
        return relative("4c8d05", address);
    }

    X86 storeRax(long address) {
        return relative("488905", address);
    }

    X86 loadRax(long address) {
        return relative("488b05", address);
    }
}
