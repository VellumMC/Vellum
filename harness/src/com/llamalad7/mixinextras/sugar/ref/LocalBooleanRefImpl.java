package com.llamalad7.mixinextras.sugar.ref;

public final class LocalBooleanRefImpl implements LocalBooleanRef {
    private boolean value;

    public LocalBooleanRefImpl() {
    }

    public LocalBooleanRefImpl(boolean value) {
        this.value = value;
    }

    @Override
    public boolean get() {
        return value;
    }

    @Override
    public void set(boolean value) {
        this.value = value;
    }
}
