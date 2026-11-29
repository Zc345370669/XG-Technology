package dev.arglasses.display;

import dev.arglasses.display.HudSpace.Rectangle;

/**
 * 准星/实体/方块 + 优先级在前的面板
 *                    |
 *                    v
 * 面板边界 --------> 避让求解 --------> 稳定偏移或淡化
 *
 * 高优先级面板先占位。低优先级只观察已提交的面板，避免相互追逐。
 */
public final class SpatialAvoidance {
    private static final int[][] STEPS = {{0, 0}, {0, -1}, {0, 1}, {-1, 0}, {1, 0},
            {-1, -1}, {1, -1}, {-1, 1}, {1, 1}};
    public record Decision(float x, float y, float fade) {}
    public static final Decision CLEAR = new Decision(0, 0, 0);

    private SpatialAvoidance() {}

    public static Decision choose(Rectangle panel, Rectangle[] occupied, int count, float width, float height,
                                  float limit, Decision last, boolean holding, boolean critical) {
        if (limit <= 0) return CLEAR;
        if (holding && (last.x != 0 || last.y != 0)
                && free(panel, occupied, count, width, height, last.x, last.y)) return last;
        if (free(panel, occupied, count, width, height, 0, 0)) return CLEAR;
        for (int step = 1; step <= 3; step++) {
            float distance = limit * step / 3;
            for (int index = 1; index < STEPS.length; index++) {
                var direction = STEPS[index];
                float extent = index < 5 ? distance : distance * .7071068f;
                float x = direction[0] * extent, y = direction[1] * extent;
                if (free(panel, occupied, count, width, height, x, y)) return new Decision(x, y, 0);
            }
        }
        // 边缘可能已经贴着屏幕，不以越界为代价挪走。次要面板更明显淡出。
        return new Decision(0, 0, critical ? .32f : .78f);
    }

    private static boolean free(Rectangle panel, Rectangle[] occupied, int count, float width, float height,
                                float dx, float dy) {
        float x = panel.x() + dx, y = panel.y() + dy;
        // 底部快捷栏自身存在经适配的边距，容许不比原位置更靠外。
        if (Math.abs(x - width / 2) + panel.halfWidth() > Math.max(width / 2, Math.abs(panel.x() - width / 2) + panel.halfWidth()) + .01f
                || Math.abs(y - height / 2) + panel.halfHeight() > Math.max(height / 2, Math.abs(panel.y() - height / 2) + panel.halfHeight()) + .01f)
            return false;
        for (int i = 0; i < count; i++) {
            Rectangle obstacle = occupied[i];
            if (Math.abs(x - obstacle.x()) < panel.halfWidth() + obstacle.halfWidth() + 2
                    && Math.abs(y - obstacle.y()) < panel.halfHeight() + obstacle.halfHeight() + 2) return false;
        }
        return true;
    }
}
