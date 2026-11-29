package dev.arglasses.upgrade;

public enum UpgradeModule {
    STORAGE_EXPANSION("storage_expansion", 36),
    TARGET_SCANNER("target_scanner", 3),
    TACTICAL_ANALYSIS("tactical_analysis", 3),
    BALLISTIC_PREDICTION("ballistic_prediction", 4),
    NAVIGATION("navigation", 3),
    PROJECTION_ENHANCEMENT("projection_enhancement", 3),
    SCAN_DISTANCE("scan_distance", 6),
    SCAN_CAPACITY("scan_capacity", 6);

    private final String id;
    private final int maxLevel;

    UpgradeModule(String id, int maxLevel) {
        this.id = id;
        this.maxLevel = maxLevel;
    }

    public String id() { return id; }
    public int maxLevel() { return maxLevel; }
    public int clamp(int level) { return Math.clamp(level, 0, maxLevel); }
    /** 老眼镜没有新组件键时仍具备基础一级，首次升级购买二级。 */
    public int effectiveLevel(int stored) {
        return Math.max(minimumLevel(), clamp(stored));
    }

    public int minimumLevel() { return this == SCAN_DISTANCE || this == SCAN_CAPACITY ? 1 : 0; }

    public int nextLevel(int stored) { return Math.min(maxLevel, effectiveLevel(stored) + 1); }
    public int costForNextLevel(int current) { return effectiveLevel(current) + 1; }
}
