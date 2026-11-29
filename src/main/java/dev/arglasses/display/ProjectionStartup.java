package dev.arglasses.display;

/** 按优先级建立投影，稳定的战斗提示跳过开机干扰。 */
public final class ProjectionStartup {
    private long started;
    private Object world;
    private boolean powered;

    public void update(Object level, boolean worn, long now) {
        update(level, worn, true, now);
    }

    public void update(Object level, boolean worn, boolean displaying, long now) {
        if (!worn || world != level) powered = false;
        world = level;
        // 菜单打开时 HUD 不绘制。等实际进入视野再开始计时，而不是在菜单中消耗动画。
        if (worn && displaying && !powered) {
            powered = true;
            started = now;
        }
    }

    /** 轻微、连续的水平错层，随校准收敛，不改变准星坐标。 */
    public float offset(long now, float speed, float strength) {
        float age = (now - started) * speed;
        if (!powered || age < 0 || age >= 850 || strength <= 0) return 0;
        return (float) Math.sin(age * .051) * 2 * strength * (1 - age / 850);
    }

    public float visibility(long now, float speed, float strength, int priority) {
        if (!powered || priority >= 100 || strength <= 0) return 1;
        float age = (now - started) * speed;
        float delay = priority >= 80 ? 120 : priority >= 55 ? 230 : 370;
        float t = Math.clamp((age - delay) / (900 - delay), 0, 1);
        return 1 - strength * (1 - t * t * (3 - 2 * t));
    }
}
