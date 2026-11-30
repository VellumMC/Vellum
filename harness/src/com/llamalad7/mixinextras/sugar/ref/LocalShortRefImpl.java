package com.llamalad7.mixinextras.sugar.ref;

public final class LocalShortRefImpl implements LocalShortRef {
    private short value;

    public LocalShortRefImpl() {
    }

    public LocalShortRefImpl(short value) {
        this.value = value;
    }

    @Override
    public short get() {
        return value;
    }

    @Override
    public void set(short value) {
        this.value = value;
    }
}
