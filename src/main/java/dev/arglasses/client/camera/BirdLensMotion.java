package dev.arglasses.client.camera;

/** 有界摄像反馈。时间单位为秒，速度由已同步实体位移按游戏刻取得。 */
final class BirdLensMotion {
    record Feedback(double sway, double lift, double travel, double pitch, double bank) {
        static final Feedback STILL = new Feedback(0, 0, 0, 0, 0);
    }

    private BirdLensMotion() {}

    static double follow(double current, double target, double seconds, double response) {
        return current + (target - current) * -Math.expm1(-Math.max(0, seconds) * response);
    }

    /** 用最短弧更新支架角度，避免同步姿态穿越 ±180° 时整圈跳变。 */
    static double angle(double current, double target, double seconds, double response, double deadZone) {
        double delta = net.minecraft.util.Mth.wrapDegrees(target - current);
        if (Math.abs(delta) <= deadZone) return current;
        return net.minecraft.util.Mth.wrapDegrees(follow(current,
                current + delta - Math.copySign(deadZone, delta), seconds, response));
    }

    static Feedback filter(Feedback a, Feedback b, double dt, double response) {
        return new Feedback(follow(a.sway, b.sway, dt, response), follow(a.lift, b.lift, dt, response),
                follow(a.travel, b.travel, dt, response), follow(a.pitch, b.pitch, dt, response),
                follow(a.bank, b.bank, dt, response));
    }

    /** 用户设定的是水平视角。Minecraft 和 JOML 都以垂直视角构造透视矩阵。 */
    static double verticalFov(double horizontal, double aspect) {
        return Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(horizontal * .5)) / Math.max(.1, aspect)));
    }
}
