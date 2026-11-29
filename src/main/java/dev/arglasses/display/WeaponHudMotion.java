package dev.arglasses.display;

/** 绝对时间驱动的武器信息栏动效，同一事件在低帧率和高帧率下产生相同的空间轨迹。 */
public final class WeaponHudMotion {
    public static final long STOW_MILLIS = 240;
    private static final long UNSET = -1;

    private long equip = UNSET, shot = UNSET, reload = UNSET, settle = UNSET, mode = UNSET, stow = UNSET;

    public void equip(long now) {
        equip = now;
        shot = reload = settle = mode = stow = UNSET;
    }

    public void fire(long now) { shot = now; }
    public void changeMode(long now) { mode = now; }
    public void beginReload(long now) { reload = now; settle = UNSET; }
    public void endReload(long now) { reload = UNSET; settle = now; }
    public void stow(long now) { if (stow == UNSET) stow = now; }

    public record Frame(float x, float y, float yaw, float roll, float scale, float alpha,
                        float layers, float sweep, float flash, float loading) {}

    /** 动画只作用于信息栏，枪械输入和准星坐标保持稳定。 */
    public Frame frame(long now, float speed, float strength) {
        float out = stow == UNSET ? 0 : progress(now, stow, STOW_MILLIS, 1);
        if (strength <= 0) return new Frame(0, 0, 0, 0, 1, out > 0 ? 0 : 1, 1, -1, 0, 0);
        float in = progress(now, equip, 540, speed);
        float entrance = (1 - in) * (1 - in) * cos(in * 8.8f);
        float kick = bounce(now, shot, 270, speed);
        float swap = bounce(now, mode, 320, speed);
        float close = bounce(now, settle, 390, speed);
        float load = reload == UNSET ? 0 : 1 - sq(1 - progress(now, reload, 220, speed));
        float flash = Math.max(sq(1 - progress(now, shot, 140, speed)),
                Math.max(sq(1 - progress(now, settle, 250, speed)), .6f * sq(1 - progress(now, mode, 220, speed))));
        float sweep = Math.min(progress(now, equip, 430, speed),
                Math.min(progress(now, mode, 290, speed), progress(now, settle, 300, speed)));
        if (sweep >= 1) sweep = -1;
        float distance = (34 * entrance + 10 * kick + 4 * swap - 6 * load + 18 * sq(out)) * strength;
        float dip = (14 * entrance - 8 * kick + 8 * load + 7 * close + 12 * sq(out)) * strength;
        float yaw = (32 * entrance + 11 * kick - 12 * load + 12 * sq(out)) * strength;
        float roll = (9 * entrance - 5 * kick - 3 * swap + 5 * load + 9 * out) * strength;
        float scale = Math.clamp(1 + strength * (-.29f * entrance + .08f * kick + .07f * close - .2f * out), .52f, 1.18f);
        float alpha = Math.min(1, .18f + in * 2.7f) * (1 - out) * (1 - out);
        float layers = .28f + .72f * Math.min(1, in * 1.7f);
        layers = Math.clamp(layers + kick * .2f + load * .25f - .5f * out, .15f, 1.35f);
        return new Frame(distance, dip, yaw, roll, scale, alpha, layers, sweep, flash, load);
    }

    public boolean stowed(long now) { return stow != UNSET && now - stow >= STOW_MILLIS; }

    private static float progress(long now, long start, long duration, float speed) {
        return start == UNSET ? 1 : Math.clamp((now - start) * speed / duration, 0, 1);
    }

    private static float bounce(long now, long start, long duration, float speed) {
        float t = progress(now, start, duration, speed);
        return sq(1 - t) * cos(t * 8);
    }

    private static float sq(float value) { return value * value; }
    private static float cos(float angle) { return (float)Math.cos(angle); }
}
