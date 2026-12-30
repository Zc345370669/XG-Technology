package dev.arglasses.physics;

import java.util.Locale;

/**
 * 弹道预测的重力来源策略。
 *
 * <p>AUTO 只采用已注册且返回有效数据的物理提供方；VANILLA 完全忽略动态结构
 * 提供方；DYNAMIC 要求存在可靠提供方，否则隐藏预测，绝不猜测结构重力。</p>
 */
public enum GravityMode {
    AUTO, VANILLA, DYNAMIC;

    private static volatile GravityMode active = AUTO;

    public static GravityMode active() { return active; }
    public static void active(GravityMode mode) { active = mode == null ? AUTO : mode; }

    public GravityMode next() { return values()[(ordinal() + 1) % values().length]; }
    public String id() { return name().toLowerCase(Locale.ROOT); }

    public static GravityMode parse(String value) {
        try {
            return value == null ? AUTO : valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return AUTO;
        }
    }
}
