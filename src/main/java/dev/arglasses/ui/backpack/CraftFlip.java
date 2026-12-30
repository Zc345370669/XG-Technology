package dev.arglasses.ui.backpack;

/** 将工作台的操作面和动画目标分开。配方变化可从当前位置反转。 */
public final class CraftFlip {
    public static final int DEFAULT_MILLIS = 400;
    private boolean target;
    private float from;
    private long start;
    private int duration;
    private boolean editing;
    private long heldPattern;
    private boolean previousAvailability;
    private long changedAt = Long.MIN_VALUE;

    public void toggle(long now, int milliseconds) {
        if (!moving(now)) turn(!target, now, milliseconds);
    }

    /** 手动回到材料时锁住当前配方，输入真正变化后恢复自动翻转。 */
    public void edit(long fingerprint, long now, int millis) {
        editing = true;
        heldPattern = fingerprint;
        turn(false, now, millis);
    }

    public void observe(boolean available, long fingerprint, long now, int millis) {
        if (available != previousAvailability) {
            previousAvailability = available;
            changedAt = now;
        }
        if (editing && fingerprint != heldPattern) editing = false;
        boolean next = available && !editing;
        // 等同一批服务器槽包到齐，连取时短暂的空结果不会翻回。
        if (next && now - changedAt < 35 || !next && !editing && now - changedAt < 100) return;
        turn(next, now, millis);
    }

    private void turn(boolean next, long now, int millis) {
        if (next == target) return;
        from = position(now);
        target = next;
        start = now;
        duration = Math.max(1, Math.round(Math.clamp(millis, 160, 1200) * Math.abs((next ? 1 : 0) - from)));
    }

    public boolean moving(long now) { return duration > 0 && now - start < duration; }

    public float position(long now) {
        if (!moving(now)) return target ? 1 : 0;
        float t = Math.clamp((now - start) / (float)duration, 0, 1);
        return from + ((target ? 1 : 0) - from) * (t * t * (3 - 2 * t));
    }

    public boolean result(long now) { return position(now) >= .5f; }

    /** 旧 2×2 样式的宽度兼容值。3×3 使用相机空间坐标与真实侧壁。 */
    public float width(long now) { return (float)Math.max(.025, Math.abs(Math.cos(Math.PI * position(now)))); }
}
