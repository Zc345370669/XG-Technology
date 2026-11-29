package dev.arglasses.client.camera;

import dev.arglasses.client.optic.OpticPolicy;
import dev.arglasses.client.optic.OpticPolicy.Rect;
import dev.arglasses.hologram.ProjectionFeedback.Pose;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.LayoutSettings;

/** 覆盖相反的近远边缘、中心连续性、非镜像、统一反投影和镜体裁切。 */
public final class AdaptiveOpticChecks {
    public static void main(String[] args) {
        var style = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION).get(LayoutSettings.Element.RECON_CAMERA);
        for (int width : new int[] {320, 640, 1280}) {
            var left = at(style, .1f * width, width);
            var center = at(style, .5f * width, width);
            var right = at(style, .9f * width, width);
            require(left.project(-72, -40).y() < left.project(72, -40).y(), "左侧窗口近边抬高");
            require(right.project(-72, -40).y() > right.project(72, -40).y(), "右侧窗口近边抬高");
            require(length(left, -72) > length(left, 72) && length(right, 72) > length(right, -72), "近边更宽");
            require(Math.abs(center.u()) + Math.abs(center.v()) + Math.abs(center.c()) < .001, "正中恢复平面");
            for (float t = .09f; t < .92f; t += .005f) {
                var plane = at(style, t * width, width);
                require(plane.project(-60, 0).x() < plane.project(60, 0).x(), "UV 顺序保持");
                var point = plane.project(-31, 15);
                var result = plane.intersect(point.x(), point.y());
                require(Math.abs(result.x() + 31) < .001 && Math.abs(result.y() - 15) < .001, "射线往返");
                var next = at(style, (t + .005f) * width, width);
                require(Math.abs(next.u() - plane.u()) < .00006, "侧边连续");
            }
        }
        System.out.println("PASS camera handedness, near edge height, center, continuity, UV winding and hit rays at 3 GUI widths");
        var covered = new Rect(.25f, .2f, .75f, .7f);
        var outside = OpticPolicy.outside(covered);
        require(outside.size() == 4, "镜体四周存在四片可见范围");
        require(Math.abs(outside.stream().mapToDouble(Rect::area).sum() + covered.area() - 1) < .00001, "无覆盖或丢失");
        for (var mode : OpticPolicy.Mode.values()) {
            boolean full = switch (mode) {
                case FULL_SCOPE, HIGH_POWER, TANK_OBSERVER, SPYGLASS -> true;
                default -> false;
            };
            require(new OpticPolicy.View(mode, null, null, false).full() == full, "策略 " + mode);
        }
        require(OpticPolicy.outside(new Rect(-.2f, -.3f, 1.2f, 1.3f)).isEmpty(), "遮罩完全覆盖");
        System.out.println("PASS optic classification and visible disjoint regions");
    }

    private static SpatialPlane at(LayoutSettings.Transform style, float x, float w) {
        return ReconPanelProjection.adaptive(style, x, 70, Pose.STILL, false, .85f,
                ReconPanelProjection.side(x, w), 20, 9, 81);
    }

    private static double length(SpatialPlane plane, float x) {
        var top = plane.project(x, -40);
        var bottom = plane.project(x, 40);
        return Math.hypot(top.x() - bottom.x(), top.y() - bottom.y());
    }

    private static void require(boolean pass, String name) {
        if (!pass) throw new AssertionError(name);
    }
}
