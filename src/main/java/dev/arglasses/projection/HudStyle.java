package dev.arglasses.projection;

import java.util.Locale;

/**
 * 两套共用布局、数据与动画通道的 HUD 材质风格。
 *
 * <p>PURE 去除装饰性大边框与面板底，只保留功能边界；ARMOR 保留科技装甲式
 * 几何线条。切换风格不会修改任何布局坐标、真实准星或火控投影。</p>
 */
public enum HudStyle {
    PURE, ARMOR;

    public enum Part {
        HUD, BACKPACK, EQUIPMENT, CRAFT, STORAGE, NETWORK, AUTOMATION, TECH, BIRD, MAP, RADIAL, SCAN, SETTINGS, JEI;
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Choice {
        GLOBAL, PURE, ARMOR;
        public String id() { return name().toLowerCase(Locale.ROOT); }
        public Choice next() { return values()[(ordinal()+1)%values().length]; }
        public static Choice parse(String name) {
            try { return valueOf(name.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException invalid) { return GLOBAL; }
        }
    }

    public HudStyle next() {
        return this == PURE ? ARMOR : PURE;
    }

    public String id() { return name().toLowerCase(Locale.ROOT); }

    public static HudStyle parse(String value) {
        try {
            return value == null ? PURE : valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return PURE;
        }
    }
}
