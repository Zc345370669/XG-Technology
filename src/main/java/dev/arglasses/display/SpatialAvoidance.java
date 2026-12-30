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

    /** 缓存同一输入场景。微小测量噪声不触发布局重算，比较始终以最近求解的几何为基准。 */
    public static final class Solver {
        private Rectangle panel;
        private Rectangle[] reserved=new Rectangle[0];
        private int used;
        private float width,height,limit;
        private boolean holding,critical;
        private Decision last= CLEAR,result=CLEAR;

        public Decision resolve(Rectangle panel,Rectangle[] obstacles,int count,float width,float height,
                                float limit,Decision last,boolean holding,boolean critical) {
            if(this.panel!=null && used==count && this.width==width && this.height==height && this.limit==limit
                    && this.holding==holding && this.critical==critical && this.last.equals(last)
                    && nearby(this.panel,panel) && unchanged(obstacles,count)) return result;
            this.panel=panel;this.width=width;this.height=height;this.limit=limit;
            this.last=last;this.holding=holding;this.critical=critical;
            if(reserved.length<count) reserved=new Rectangle[count];
            System.arraycopy(obstacles,0,reserved,0,count);
            used=count;
            return result=choose(panel,obstacles,count,width,height,limit,last,holding,critical);
        }

        private boolean unchanged(Rectangle[] obstacles,int count) {
            for(int i=0;i<count;i++) if(!nearby(reserved[i],obstacles[i])) return false;
            return true;
        }

        private static boolean nearby(Rectangle a,Rectangle b) {
            return a==b || Math.abs(a.x()-b.x())<.18f && Math.abs(a.y()-b.y())<.18f
                    && Math.abs(a.halfWidth()-b.halfWidth())<.18f && Math.abs(a.halfHeight()-b.halfHeight())<.18f;
        }

        public void reset() {panel=null;}
    }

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
