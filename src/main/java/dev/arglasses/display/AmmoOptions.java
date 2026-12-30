package dev.arglasses.display;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Properties;

/** 原布局编辑器的弹药数字与反馈参数。旧文件缺少字段时使用新默认值。 */
public final class AmmoOptions {
    public enum Parameter {
        CURRENT(1, .55f, 1.8f, .05f), CAPACITY(.70f, .40f, 1.35f, .05f), GAP(1, 0, 6, .25f),
        FIRE(1, 0, 1.5f, .05f), MILESTONE(1, 0, 1.5f, .05f), JUMP(5, 0, 9, .5f),
        FIRE_SCALE(1.25f, 1, 1.6f, .05f), MILESTONE_SCALE(1.65f, 1, 2, .05f),
        RECOVERY(1, .4f, 2.5f, .1f), GLOW(.8f, 0, 1, .05f),
        SHADOW(.35f, 0, 1, .05f), DURATION(460, 160, 850, 20);

        public final float initial, min, max, step;
        Parameter(float initial, float min, float max, float step) {
            this.initial = initial;
            this.min = min;
            this.max = max;
            this.step = step;
        }
        public String key() { return "ammo.arglasses." + name().toLowerCase(Locale.ROOT); }
    }

    private final EnumMap<Parameter, Float> values = new EnumMap<>(Parameter.class);

    public float get(Parameter p) { return values.getOrDefault(p, p.initial); }
    public void set(Parameter p, float n) { values.put(p, Float.isFinite(n) ? Math.clamp(n, p.min, p.max) : p.initial); }
    /** 保留旧配置键，但备用弹药最终必须小于当前弹匣数字。 */
    public float reserveSize() { return Math.min(get(Parameter.CAPACITY), get(Parameter.CURRENT) * .78f); }
    public void reset() { values.clear(); }

    public void load(Properties properties) {
        reset();
        for (var p : Parameter.values()) {
            try { set(p, Float.parseFloat(properties.getProperty(p.key(), Float.toString(p.initial)))); }
            catch (NumberFormatException invalid) { set(p, p.initial); }
        }
    }

    public void save(Properties properties) {
        for (var p : Parameter.values()) properties.setProperty(p.key(), Float.toString(get(p)));
    }
}
