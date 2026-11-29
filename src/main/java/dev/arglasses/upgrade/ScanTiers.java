package dev.arglasses.upgrade;

/** 两条扫描升级与情报卡共用的数值规则。完整停留时间以游戏刻计。 */
public final class ScanTiers {
    private static final int[] DISTANCE = {16, 24, 32, 48, 64, 80};
    private static final int[] CAPACITY = {2, 4, 6, 8, 12, 16};

    private ScanTiers() {}

    public static int distance(int level) { return DISTANCE[Math.clamp(level, 1, 6) - 1]; }
    public static int capacity(int level) { return CAPACITY[Math.clamp(level, 1, 6) - 1]; }

    public static int hold(int population, boolean focused) {
        if (focused || population <= 2) return 100;
        if (population <= 4) return 90;
        if (population <= 6) return 80;
        if (population <= 8) return 70;
        return population <= 12 ? 60 : 50;
    }

    public static float scale(double distance, float start, float minimum) {
        double offset = distance - start;
        if (offset <= 0) return 1;
        if (offset <= 15) return (float) (1 - .15 * offset / 15);
        if (offset <= 35) return (float) (.85 - .15 * (offset - 15) / 20);
        return (float) (.70 + (minimum - .70) * Math.clamp((offset - 35) / 30, 0, 1));
    }
}
