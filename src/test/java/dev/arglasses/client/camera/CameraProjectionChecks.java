package dev.arglasses.client.camera;

import static dev.arglasses.client.camera.HeadDetection.projectHead;
import dev.arglasses.core.config.FusionConfig.CameraQuality;
import dev.arglasses.core.scheduler.PerformanceCoordinator;
import dev.arglasses.ui.LayoutSettings;
import java.util.Objects;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** 覆盖远近缩放、高空俯视、主视角隔离和旧布局的摄像头默认值。 */
public final class CameraProjectionChecks {
    public static void main(String[] args) throws Exception {
        var lens = new Matrix4f().perspective((float)Math.toRadians(70), 16f / 9, .05f, 128);
        var near = Objects.requireNonNull(projectHead(new Vec3(0, 0, -4), .27, lens, 0));
        var far = Objects.requireNonNull(projectHead(new Vec3(0, 0, -22), .27, lens, 0));
        check(near.x1() - near.x0() > 4 * (far.x1() - far.x0()), "距离缩放");
        var downward = new Matrix4f(lens).rotateX((float)Math.PI / 2);
        var aerial = Objects.requireNonNull(projectHead(new Vec3(0, -24, 0), .27, downward, 0));
        check(Math.abs(aerial.y0() + aerial.y1() - 1) < .001, "俯视目标居中");
        check(projectHead(new Vec3(0, 0, 8), .27, lens, 0) == null, "相机背面");
        check(!CameraContext.PLAYER.permitsDetection() && CameraContext.BIRD_FULLSCREEN.permitsDetection()
                && CameraContext.BIRD_WINDOW.permitsDetection(), "上下文隔离");
        var budget = new PerformanceCoordinator();
        check(budget.frameDue(1_000, CameraQuality.BALANCED)
                && !budget.frameDue(30_000_000, CameraQuality.BALANCED)
                && budget.frameDue(40_000_000, CameraQuality.BALANCED), "30 FPS 时间预算");
        var layout = LayoutSettings.importLayout("#AR Glasses first-person layout\npreset=CUSTOM\nhotbar.x=18");
        var camera = LayoutSettings.Element.RECON_CAMERA;
        check(layout.get(camera).visible() && layout.get(LayoutSettings.Element.HOTBAR).x() == 18,
                "旧布局数据及默认镜头");
        var edited = layout.edit(camera, layout.get(camera).move(12, -4).update(6, 25).toggle());
        check(LayoutSettings.importLayout(LayoutSettings.exportLayout(edited)).get(camera).equals(edited.get(camera)),
                "摄像头布局往返");
        System.out.println("CameraProjectionChecks: PASS");
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }
}
