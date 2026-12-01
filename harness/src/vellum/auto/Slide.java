package vellum.auto;

/** How far a panel has slid out, from 0 (closed) to 1 (open), easing as it arrives. */
public final class Slide {
    private final long nanos;
    private double progress;
    private long last;

    public Slide(long millis) {
        this.nanos = millis * 1_000_000;
    }

    public void start(long now) {
        last = now;
    }

    public double step(boolean open, long now) {
        double moved = (double) Math.max(0, now - last) / nanos;
        last = now;
        progress = Math.clamp(progress + (open ? moved : -moved), 0, 1);
        double left = 1 - progress;
        return 1 - left * left * left;
    }
}
