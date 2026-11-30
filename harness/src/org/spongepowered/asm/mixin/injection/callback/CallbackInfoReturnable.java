package org.spongepowered.asm.mixin.injection.callback;

public class CallbackInfoReturnable<R> extends CallbackInfo {
    private R returnValue;

    public CallbackInfoReturnable(String name, boolean cancellable) {
        super(name, cancellable);
    }

    public CallbackInfoReturnable(String name, boolean cancellable, R returnValue) {
        super(name, cancellable);
        this.returnValue = returnValue;
    }

    public R getReturnValue() {
        return returnValue;
    }

    public void setReturnValue(R value) {
        cancel();
        returnValue = value;
    }

    public byte getReturnValueB() {
        return (Byte) returnValue;
    }

    public char getReturnValueC() {
        return (Character) returnValue;
    }

    public double getReturnValueD() {
        return (Double) returnValue;
    }

    public float getReturnValueF() {
        return (Float) returnValue;
    }

    public int getReturnValueI() {
        return (Integer) returnValue;
    }

    public long getReturnValueJ() {
        return (Long) returnValue;
    }

    public short getReturnValueS() {
        return (Short) returnValue;
    }

    public boolean getReturnValueZ() {
        return (Boolean) returnValue;
    }
}
