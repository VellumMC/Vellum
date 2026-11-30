package vellum.installer.ui;

public final class Anim {
    private float value;
    private float target;
    private final float rate;

    Anim(float initial, float rate) {
        this.value = initial;
        this.target = initial;
        this.rate = rate;
    }

    public float get() {
        return value;
    }

    public float target() {
        return target;
    }

    public void to(float t) {
        target = t;
    }

    public void snap(float v) {
        value = v;
        target = v;
    }

    public void snapToTarget() {
        value = target;
    }

    boolean active() {
        return value != target;
    }

    void step(float seconds) {
        if (value == target) {
            return;
        }
        value += (target - value) * (1f - (float) Math.exp(-seconds * rate));
        if (Math.abs(target - value) < 0.002f) {
            value = target;
        }
    }
}
