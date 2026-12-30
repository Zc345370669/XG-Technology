package dev.arglasses.display;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Properties;
import dev.arglasses.projection.ProjectionSettings.Feature;

/**
 * 【模块关系】配置文件 / 布局调节 -> 显示策略 -> HUD 调度
 * 三个预设分别保存覆盖值。手动查看由游戏输入触发；显式关闭的功能不参与绘制。
 */
public final class DisplayProfile {
    public enum Preset { SMART, FULL, IMMERSIVE }
    public enum Mode { ALWAYS, AUTO, MANUAL, OFF }

    public Preset active = Preset.SMART;
    private final EnumMap<Preset, EnumMap<Feature, Mode>> modes = new EnumMap<>(Preset.class);

    public DisplayProfile() {
        for (Preset preset : Preset.values()) modes.put(preset, new EnumMap<>(Feature.class));
    }

    public Mode mode(Feature feature) {
        var override = modes.get(active).get(feature);
        if (override != null) return override;
        return switch (feature) {
            case INVENTORY, PULSE, LOCK, ENHANCEMENT -> Mode.MANUAL;
            case CROSSHAIR -> Mode.ALWAYS;
            case WARNING -> Mode.AUTO;
            case HEALTH, ARMOR, FOOD, XP, HOTBAR -> active == Preset.IMMERSIVE ? Mode.OFF : Mode.ALWAYS;
            case TACTICAL, KILL -> Mode.AUTO;
            case NAVIGATION -> switch (active) {
                case FULL -> Mode.ALWAYS;
                case SMART -> Mode.AUTO;
                case IMMERSIVE -> Mode.OFF;
            };
            default -> active == Preset.IMMERSIVE ? Mode.OFF : Mode.AUTO;
        };
    }

    public void restoreSmart() { active=Preset.SMART; modes.get(active).clear(); }

    public void set(Feature feature, Mode mode) { modes.get(active).put(feature, mode); }

    public void load(Properties properties) {
        active = parse(Preset.class, properties.getProperty("display.preset"), Preset.SMART);
        for (var preset : Preset.values()) for (var feature : Feature.values()) {
            var mode = parse(Mode.class, properties.getProperty(key(preset, feature)), null);
            if (mode != null) modes.get(preset).put(feature, mode);
        }
    }

    public void save(Properties properties) {
        properties.setProperty("display.preset", active.name());
        modes.forEach((preset, values) -> values.forEach((feature, mode) ->
                properties.setProperty(key(preset, feature), mode.name())));
    }

    private static String key(Preset preset, Feature feature) {
        return ("display." + preset.name() + "." + feature.name()).toLowerCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String name, E fallback) {
        try {
            return name == null ? fallback : Enum.valueOf(type, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
