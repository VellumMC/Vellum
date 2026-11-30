package org.spongepowered.asm.mixin.injection.invoke.arg;

public final class ArgsImpl extends Args {
    public ArgsImpl(Object[] values) {
        super(values);
    }

    @Override
    public <T> void set(int index, T value) {
        values[index] = value;
    }

    @Override
    public void setAll(Object... newValues) {
        if (newValues.length != values.length) {
            throw new IllegalArgumentException("Incorrect number of arguments " + newValues.length + ", expected " + values.length);
        }
        System.arraycopy(newValues, 0, values, 0, newValues.length);
    }
}
