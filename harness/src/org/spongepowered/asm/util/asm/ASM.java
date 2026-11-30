package org.spongepowered.asm.util.asm;

import org.objectweb.asm.Opcodes;

public final class ASM {
    public static final int API_VERSION = Opcodes.ASM9;

    private ASM() {
    }

    public static boolean isAtLeastVersion(int major) {
        return getApiVersionMajor() >= major;
    }

    public static boolean isAtLeastVersion(int major, int minor) {
        return getApiVersionMajor() > major || getApiVersionMajor() == major && getApiVersionMinor() >= minor;
    }

    public static boolean isAtLeastVersion(int major, int minor, int patch) {
        return isAtLeastVersion(major, minor) && (getApiVersionMajor() > major || getApiVersionMinor() > minor || patch <= 0);
    }

    public static int getApiVersionMajor() {
        return (API_VERSION >> 16) & 0xFF;
    }

    public static int getApiVersionMinor() {
        return API_VERSION & 0xFF;
    }

    public static String getApiVersionString() {
        return getApiVersionMajor() + "." + getApiVersionMinor();
    }
}
