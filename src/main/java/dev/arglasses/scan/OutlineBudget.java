package dev.arglasses.scan;

/** 可测的预算和优先级规则。瞄准目标始终排在附近常规目标前。 */
public final class OutlineBudget {
    private OutlineBudget() {}

    public static int limit(int setting, int quality) {
        return Math.min(Math.clamp(setting,1,16),Math.clamp(quality,1,16));
    }

    public static int compare(boolean focused, double distance, int id,
                              boolean otherFocused, double otherDistance, int otherId) {
        int focus = Boolean.compare(otherFocused, focused);
        if (focus != 0) return focus;
        int depth = Double.compare(distance, otherDistance);
        return depth != 0 ? depth : Integer.compare(id, otherId);
    }

    public static int samplePixels(int pixels, int divisor) {
        return Math.max(1, Math.ceilDiv(pixels,divisor));
    }
}
