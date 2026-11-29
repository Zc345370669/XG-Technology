package dev.arglasses.upgrade;

/** 用原版分段经验曲线核算返还上限，防止在高经验等级兑换出更多经验点。 */
public final class XpLevels {
    public record Position(int level, int progress) {}
    private static final int MAX_LEVEL = (Integer.MAX_VALUE - 1) / 9;

    private XpLevels() {}

    public static int needed(int level) {
        if (level < 15) return 7 + 2 * level;
        if (level < 30) return 37 + 5 * (level - 15);
        return 112 + 9 * (level - 30);
    }

    public static long total(int inputLevel, float progress) {
        int level = Math.clamp(inputLevel, 0, MAX_LEVEL);
        return start(level) + Math.clamp(Math.round(progress * needed(level)), 0, needed(level) - 1);
    }

    private static long start(long level) {
        if (level <= 16) return level * (level + 6);
        if (level <= 31) return (level * (5 * level - 81) + 720) / 2;
        return (level * (9 * level - 325) + 4440) / 2;
    }

    public static long refund(int current, float progress, int paidLevels, long paidPoints) {
        if (paidLevels <= 0 || paidPoints <= 0) return 0;
        int after = (int)Math.clamp((long)current + paidLevels, 0, MAX_LEVEL);
        return Math.clamp(total(after, progress) - total(current, progress), 0, paidPoints);
    }

    public static Position position(long points) {
        int low = 0, high = MAX_LEVEL;
        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            if (start(mid) <= points) low = mid;
            else high = mid - 1;
        }
        return new Position(low, (int)Math.clamp(points - start(low), 0, needed(low) - 1));
    }
}
