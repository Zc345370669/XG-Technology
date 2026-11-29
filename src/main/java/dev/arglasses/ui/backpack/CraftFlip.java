package dev.arglasses.ui.backpack;

/** Time-driven card flip. A face is interactive only after both halves of the rotation finish. */
public final class CraftFlip {
    public static final int DEFAULT_MILLIS = 400;
    private boolean result;
    private boolean target;
    private long until;
    private int duration;

    public void toggle(long now, int milliseconds) {
        if (moving(now)) return;
        result = target;
        target = !result;
        duration = Math.clamp(milliseconds, 160, 1200);
        until = now + duration;
    }

    public boolean moving(long now) { return now < until; }

    public boolean result(long now) {
        return moving(now) && until - now > duration / 2.0 ? result : target;
    }

    public float width(long now) {
        if (!moving(now)) return 1;
        double p = (now - (until - duration)) / (double) duration;
        double smooth = dev.arglasses.projection.HologramPalette.ease((float)p);
        return (float)Math.max(.025, Math.abs(Math.cos(Math.PI * smooth)));
    }
}
