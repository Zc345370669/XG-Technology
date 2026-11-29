package dev.arglasses.scan;

/** 冷却只记录得到有效地表后真正开始的扫描。视觉余辉不推进数值波前。 */
public final class ScanTimeline {
    private long next;
    public boolean ready(long tick, boolean active) { return !active && tick >= next; }
    public void started(long tick, int cooldown) { next = tick + cooldown; }
    public void reset() { next = 0; }

    public static double distance(double age, double speed, double limit) {
        return Math.clamp(age * speed, 0, limit);
    }

    public static boolean crossed(double arrival, double previous, double current, double tolerance) {
        if (current <= previous || arrival > current) return false;
        if (arrival == 0) return previous == 0;
        return arrival > Math.max(0, previous - tolerance);
    }
}
