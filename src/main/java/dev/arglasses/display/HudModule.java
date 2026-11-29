package dev.arglasses.display;

import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.projection.ProjectionSettings.Feature;
import java.util.EnumMap;

/** 一级 HUD 投影的注册表。深度单位是虚拟相机像素，优先级较高的模块首先保留可见空间。 */
public enum HudModule {
    CROSSHAIR(Element.CROSSHAIR, 0, 0, 16, 16, 0, 120),
    WARNING(Element.WARNING, 0, -65, 106, 14, 8, 110),
    HEALTH(Element.HEALTH, -48, -35, 88, 14, 20, 95),
    ARMOR(Element.ARMOR, -48, -50, 88, 14, 29, 94),
    HOTBAR(Element.HOTBAR, 0, -14, 204, 24, 13, 112),
    FOOD(Element.FOOD, 48, -35, 88, 14, 30, 84),
    AIR(Element.AIR, 48, -50, 88, 14, 31, 87),
    XP(Element.XP, 48, -65, 88, 14, 66, 62),
    EFFECTS(Element.EFFECTS, -14, 15, 25, 24, 53, 71),
    BOSS(Element.BOSS, 0, 14, 146, 20, 65, 89),
    SCANNER(Element.SCANNER, 0, 28, 99, 27, 44, 92),
    AMMO(Element.AMMO, 64, 52, 94, 16, 26, 95),
    FLIGHT_INSTRUMENTS(Element.FLIGHT_INSTRUMENTS, -77, -55, 124, 38, 46, 86),
    LEAD(Element.LEAD, 0, 0, 112, 12, 0, 108),
    ARTILLERY(Element.ARTILLERY, 0, 0, 148, 16, 0, 108),
    NAVIGATION(Element.NAVIGATION, 0, 34, 118, 14, 75, 52),
    TACTICAL(Element.TACTICAL, 0, 0, 70, 55, 10, 100),
    DAMAGE(Element.DAMAGE, 28, -22, 24, 21, 30, 100),
    KILL(Element.KILL, 0, 35, 70, 15, 38, 80);

    public static final HudModule[] VALUES = values();
    private static final EnumMap<Element, HudModule> ELEMENTS = new EnumMap<>(Element.class);
    static { for (var module : VALUES) ELEMENTS.put(module.element, module); }

    public final Element element;
    public final Feature feature;
    public final int x, y, width, height, depth, priority;

    HudModule(Element element, int x, int y, int width, int height, int depth, int priority) {
        this.element = element;
        feature = Feature.valueOf(element.name());
        this.x = x; this.y = y; this.width = width; this.height = height; this.depth = depth; this.priority = priority;
    }

    public static HudModule of(Element element) { return ELEMENTS.get(element); }
    public boolean steady() { return this == CROSSHAIR || this == LEAD || this == ARTILLERY || this == TACTICAL; }
    public boolean bottom() { return this == HEALTH || this == ARMOR || this == HOTBAR || this == FOOD || this == AIR || this == XP; }
    public boolean top() { return this == BOSS || this == EFFECTS || this == NAVIGATION; }
    public boolean primaryCombat() { return this == HEALTH || this == ARMOR || this == AMMO || this == SCANNER; }
}
