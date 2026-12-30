package dev.arglasses.client.map;

/** 测绘科技调节客户端已加载地表的取样预算，零级保留基线。 */
public record SurveyProfile(int level) {
    public SurveyProfile {
        level = Math.clamp(level, 0, 5);
    }

    public int radius(boolean bird) { return (bird ? 38 : 24) + 2 * level; }
    public int reach(boolean bird) { return (bird ? 45 : 31) + 2 * level; }
    public int columns(boolean bird, boolean open) {
        int base = bird ? open ? 43 : 27 : open ? 34 : 24;
        return base + (open ? 3 : 1) * level;
    }
    public int sampleInterval(int base) { return Math.max(2,base - level/2); }
    public int shellBudget() { return 2 + level / 2; }
    public int markerInterval(boolean underLoad) { return underLoad ? 20 : Math.max(5, 10 - level); }
    public int refreshAge() { return 160 - 12 * level; }
    public boolean showsTerrainDetails() { return level >= 1; }
}
