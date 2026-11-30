package com.llamalad7.mixinextras.sugar.ref;

public final class LocalCharRefImpl implements LocalCharRef {
    private char value;

    public LocalCharRefImpl() {
    }

    public LocalCharRefImpl(char value) {
        this.value = value;
    }

    @Override
    public char get() {
        return value;
    }

    @Override
    public void set(char value) {
        this.value = value;
    }
}
