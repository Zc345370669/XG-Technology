package dev.arglasses.client.camera;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/** 验证同一水平视角的宽高比转换和连续阻尼；实机空间变换另由游戏启动覆盖。 */
public final class BirdLensChecks {
    public static void main(String[] args) {
        for (double aspect : new double[] {4d / 3, 16d / 9, 21d / 9}) {
            for (double hfov : new double[] {80, 110, 130}) {
                var matrix = new Matrix4f().perspective(
                        (float)Math.toRadians(BirdLensMotion.verticalFov(hfov, aspect)), (float)aspect, .05f, 256);
                float edge = (float)Math.tan(Math.toRadians(hfov * .5));
                var projected = new Vector4f(edge, 0, -1, 1).mul(matrix);
                require(Math.abs(projected.x / projected.w - 1) < 1e-5, "水平边缘随宽高比保持");
            }
        }
        for (int fps : new int[] {20, 30, 60, 144}) {
            double offset = 30;
            for (int i = 0; i < fps; i++) offset = BirdLensMotion.follow(offset, 0, 1d / fps, 12);
            require(Math.abs(offset - 30 * Math.exp(-12)) < 1e-9, "阻尼按时间推进、不依赖 FPS");
        }
        var current = new BirdLensMotion.Feedback(0, .12, -.02, -4, 9);
        var result = BirdLensMotion.filter(current, BirdLensMotion.Feedback.STILL, .5, 9);
        require(result.lift() > 0 && result.lift() < .002 && result.bank() < .11, "冲击回正无漂移");
        double wrapped = BirdLensMotion.angle(179, -179, .018, 8.5, .45);
        require(Math.abs(net.minecraft.util.Mth.wrapDegrees(wrapped - 179)) < 1, "yaw follows shortest arc");
        double steady = 0;
        for (int i = 0; i < 240; i++) steady = BirdLensMotion.angle(steady, i % 2 == 0 ? 1.25 : -1.25, .05, 8.5, 1.35);
        require(steady == 0, "follow dead zone rejects sustained small reversals");
        System.out.println("PASS 80/110/130 degree horizontal optics at three aspects and stable damping at 20–144 FPS");
    }

    private static void require(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
