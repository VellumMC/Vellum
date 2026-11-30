package com.llamalad7.mixinextras.sugar.ref;

public final class LocalRefImpl<T> implements LocalRef<T> {
    private T value;

    public LocalRefImpl() {
    }

    public LocalRefImpl(T value) {
        this.value = value;
    }

    @Override
    public T get() {
        return value;
    }

    @Override
    public void set(T value) {
        this.value = value;
    }
}
