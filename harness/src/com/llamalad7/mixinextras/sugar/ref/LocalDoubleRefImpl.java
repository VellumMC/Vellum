package com.llamalad7.mixinextras.sugar.ref;

public final class LocalDoubleRefImpl implements LocalDoubleRef {
    private double value;

    public LocalDoubleRefImpl() {
    }

    public LocalDoubleRefImpl(double value) {
        this.value = value;
    }

    @Override
    public double get() {
        return value;
    }

    @Override
    public void set(double value) {
        this.value = value;
    }
}
