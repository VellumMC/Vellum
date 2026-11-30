package com.llamalad7.mixinextras.sugar.ref;

public final class LocalIntRefImpl implements LocalIntRef {
    private int value;

    public LocalIntRefImpl() {
    }

    public LocalIntRefImpl(int value) {
        this.value = value;
    }

    @Override
    public int get() {
        return value;
    }

    @Override
    public void set(int value) {
        this.value = value;
    }
}
