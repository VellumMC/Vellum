package com.llamalad7.mixinextras.sugar.ref;

public final class LocalByteRefImpl implements LocalByteRef {
    private byte value;

    public LocalByteRefImpl() {
    }

    public LocalByteRefImpl(byte value) {
        this.value = value;
    }

    @Override
    public byte get() {
        return value;
    }

    @Override
    public void set(byte value) {
        this.value = value;
    }
}
