package dev.arglasses.core.smart;

/**
 * 科技升级的纯数据规则，独立于 NeoForge 注册表，供服务端和离线回归共用。
 */
public final class TechRules {
    public static final int MODULES = 7;
    public static final int MAX_LEVEL = 5;
    private static final int[] EXTRA = {0, 18, 36, 54, 72, 108};
    private static final int[] COST = {1, 1, 1, 1, 1};

    private TechRules() {}

    public static int cost(int currentLevel) {
        return currentLevel < 0 || currentLevel >= COST.length ? 1 : COST[currentLevel];
    }

    public static int extra(int level) {
        return EXTRA[Math.clamp(level, 0, EXTRA.length - 1)];
    }

    public static int levelCount() { return MAX_LEVEL; }
    public static int moduleCount() { return MODULES; }
}
