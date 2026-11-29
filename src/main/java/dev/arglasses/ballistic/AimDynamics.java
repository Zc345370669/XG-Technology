package dev.arglasses.ballistic;

/** 有界显示滤波。预测坐标不经过此滤波，滤波值只供刻度尺绘制。 */
public final class AimDynamics {
    private AimDynamics() {}

    public static float follow(float from, float to, float dt, float rate, boolean animated) {
        if (!animated || !Float.isFinite(from)) return to;
        float gap=Math.abs(from-to);
        double blend=-Math.expm1(-Math.clamp(dt,0,100)*Math.max(.25,rate)/(35+Math.min(28,gap*.7)));
        float next=(float)(from+(to-from)*blend);
        // 幅度上限防止高速切向运动令显示长期落后。
        return to+Math.clamp(next-to,-12,12);
    }

    public static double gravityDrop(double ticks, double gravity, double drag) {
        if (!(ticks>0) || !Double.isFinite(ticks) || ticks>120) return 0;
        int full=(int)ticks;
        double displacement=0, velocity=0;
        for(int i=0;i<full;i++){
            displacement+=velocity;
            velocity=velocity*drag+gravity;
        }
        return displacement+(ticks-full)*velocity;
    }

    /** 加速度只作用于前三刻，加速引起的相对位移也限制到半格。 */
    public static double accelerationTime(double ticks) {
        double bounded=Math.clamp(ticks,0,3);
        return .5*bounded*bounded;
    }
}
