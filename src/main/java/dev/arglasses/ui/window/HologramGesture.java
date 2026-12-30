package dev.arglasses.ui.window;

/** 一次连续点击只能打开一个窗口。跨目标、拖动和过期都会取消配对。 */
public final class HologramGesture {
    private Object target;
    private long clickedAt;
    private double x, y;

    public boolean click(Object key, double px, double py, long now) {
        if (key != null && key.equals(target) && now >= clickedAt && now - clickedAt <= 360
                && Math.hypot(px - x, py - y) <= 7) {
            reset();
            return true;
        }
        target = key;
        x = px;
        y = py;
        clickedAt = now;
        return false;
    }

    public void reset() { target = null; }

    public static double snap(double offset, double extent) {
        return Math.abs(offset) <= extent ? 0 : offset;
    }
}
