package com.llamalad7.mixinextras.sugar.ref;

public final class LocalFloatRefImpl implements LocalFloatRef {
    private float value;

    public LocalFloatRefImpl() {
    }

    public LocalFloatRefImpl(float value) {
        this.value = value;
    }

    @Override
    public float get() {
        return value;
    }

    @Override
    public void set(float value) {
        this.value = value;
    }
}
