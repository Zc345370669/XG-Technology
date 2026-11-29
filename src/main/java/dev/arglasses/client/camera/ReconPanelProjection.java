package dev.arglasses.client.camera;

import dev.arglasses.hologram.ProjectionFeedback.Pose;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.LayoutSettings.Transform;

/** 摄像头画面、边框和编辑器命中共用中心及透视截面。 */
public final class ReconPanelProjection {
    static final int WIDTH = 144, HEIGHT = 81, HEADER = 14;
    private ReconPanelProjection() {}

    /** 旋转采用固定局部原点。组件出界时由视口裁切，中心不随外接矩形移动。 */
    public static SpatialPlane plane(Transform style, float anchorX, float anchorY, Pose motion, boolean front) {
        return adaptive(style, anchorX, anchorY, motion, front, 1, 1, 20, 8, HEIGHT);
    }

    public static SpatialPlane plane(Transform style, float anchorX, float anchorY, Pose motion, boolean front,
                                     float scale, float turn, int height) {
        return adaptive(style, anchorX, anchorY, motion, front, scale, 1, turn, 8, height);
    }

    /** 从中线计算无跳变的有符号侧向值；实际位置可来自布局拖动或避让后的弹簧。 */
    public static float side(float x, float width) {
        float relative = Math.clamp((2 * x / Math.max(1, width) - 1) / .75f, -1, 1);
        return relative * Math.abs(relative) * (3 - 2 * Math.abs(relative));
    }

    /** 正 yaw 让右边离观察者更近。水平滚转抬高近侧边缘，镜像切换不改变纹理坐标。 */
    public static SpatialPlane adaptive(Transform style, float anchorX, float anchorY, Pose motion, boolean front,
                                        float scale, float side, float turn, float rise, int height) {
        float pitch = front ? 0 : Math.clamp(rise * Math.abs(side) + style.pitch() + motion.pitch(), -65, 65);
        float yaw = front ? 0 : Math.clamp(style.yaw() + side * turn + motion.yaw(), -65, 65);
        float roll = front ? 0 : Math.clamp(style.roll() - side * rise + motion.roll(), -58, 58);
        return SpatialPlane.create(anchorX + style.x() + motion.x(), anchorY + style.y() + motion.y(),
                style.depth() + motion.depth() + Math.abs(side) * turn * .34f, style.scale() * scale,
                pitch, yaw, roll, 375, Math.max(150, height + HEADER))
                .perspective(front ? 0 : style.perspective());
    }

    /** 以实际倾斜四边形反投影，标题栏也计入可拖动面。 */
    public static boolean hit(SpatialPlane plane, double x, double y) {
        return hit(plane, x, y, HEIGHT);
    }

    public static boolean hit(SpatialPlane plane, double x, double y, int height) {
        var p = plane.intersect(x, y);
        return p.x() >= -WIDTH / 2 && p.x() <= WIDTH / 2
                && p.y() >= -height / 2 - HEADER && p.y() <= height / 2;
    }
}
