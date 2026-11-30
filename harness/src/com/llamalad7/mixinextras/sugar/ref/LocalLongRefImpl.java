package com.llamalad7.mixinextras.sugar.ref;

public final class LocalLongRefImpl implements LocalLongRef {
    private long value;

    public LocalLongRefImpl() {
    }

    public LocalLongRefImpl(long value) {
        this.value = value;
    }

    @Override
    public long get() {
        return value;
    }

    @Override
    public void set(long value) {
        this.value = value;
    }
}
