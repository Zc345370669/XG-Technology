/* AR Recon Bird | 导航卡住检测器 | 中文开发说明
 * 独立纯 Java 逻辑：无 Minecraft API 依赖，便于第三方编写单元测试。
 * 每隔 20 Tick 取样，连续 3 次移动不足 0.35 格才报告卡住。
 * 只报告检测结果，不能直接移动实体或修改世界。
 */
package dev.arglasses.reconbird.module.navigation;

/** 按二维/三维位置数值记录推进情况的轻量检测器。 */
public final class StuckRecoveryTracker {
    private static final int INTERVAL = 20;
    private static final double MIN_PROGRESS_SQUARED = 0.35 * 0.35;
    private long lastTick = Long.MIN_VALUE;
    private double x, y, z;
    private int noProgress;
    private boolean moving;

    public void reset() { lastTick = Long.MIN_VALUE; noProgress = 0; moving = false; }
    public boolean moving() { return moving; }

    /** @return 连续多次缺少位移时返回 true，调用方可尝试重新规划。 */
    public boolean sample(double px, double py, double pz, long tick) {
        if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)) return false;
        if (lastTick == Long.MIN_VALUE || tick < lastTick) {
            x = px; y = py; z = pz; lastTick = tick; noProgress = 0; moving = false;
            return false;
        }
        if (tick - lastTick < INTERVAL) return false;
        double dx = px - x, dy = py - y, dz = pz - z;
        moving = dx * dx + dy * dy + dz * dz >= MIN_PROGRESS_SQUARED;
        noProgress = moving ? 0 : Math.min(3, noProgress + 1);
        x = px; y = py; z = pz; lastTick = tick;
        if (noProgress >= 3) { noProgress = 0; return true; }
        return false;
    }
}
