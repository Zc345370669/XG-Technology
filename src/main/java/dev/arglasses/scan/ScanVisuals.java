package dev.arglasses.scan;

/** 游戏刻尺度的波前、网格和目标动画，在客户端暂停时随同地形时钟停止。 */
public final class ScanVisuals {
    private ScanVisuals() {}
    public static float smooth(double value) {
        float t=(float)Math.clamp(value,0,1);
        return t*t*(3-2*t);
    }
    public static float waveFade(double time, double limit, double duration) {
        return 1-smooth((time-limit)/duration);
    }
    public static float grid(double age, double linger) {
        return age < 0 ? 0 : smooth((age+.30)/1.7)*(1-smooth(age/linger));
    }
    public static float panel(double age, double hold, double fade) {
        return smooth((age+.45)/4)*(1-smooth((age-hold)/fade));
    }
    public static float outline(double ticks) {
        if (ticks < 0 || ticks >= 22) return 0;
        double rise=smooth((ticks+.4)/2);
        double pulse=Math.exp(-Math.pow((ticks-8.5)/1.65,2));
        return (float)(rise*(.73+.27*pulse)*(1-smooth((ticks-11)/11)));
    }
    public static float shrink(float opacity) { return .82f + .18f * opacity; }
}
