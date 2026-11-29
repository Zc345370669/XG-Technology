package dev.arglasses.hotbar;

public final class Carousel {
    public static final int SIZE = 9;
    private static final double SMOOTH_MS = 62;
    private int selected = -1;
    private double offset;
    private long lastTime;

    public void reset() {
        selected = -1;
        offset = 0;
    }

    public double update(int next, long time) {
        return update(next, time, 1);
    }

    public double update(int next, long time, float speed) {
        if (selected < 0 || speed <= 0) {
            selected = next;
            lastTime = time;
            return 0;
        }
        long elapsed = Math.max(0, time - lastTime);
        if (elapsed > 350) {
            selected = next;
            lastTime = time;
            offset = 0;
            return 0;
        }
        offset *= Math.exp(-elapsed * speed / SMOOTH_MS);
        offset += Math.floorMod(next - selected + 4, SIZE) - 4;
        offset = wrap(offset);
        selected = next;
        lastTime = time;
        return offset;
    }

    public static int index(int selected, int relative) { return Math.floorMod(selected + relative, SIZE); }

    public static double wrap(double location) {
        return location - SIZE * Math.floor((location + SIZE * 0.5) / SIZE);
    }
}
