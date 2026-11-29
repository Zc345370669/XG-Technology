package dev.arglasses.display;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Properties;

/** 武器面板选项独立保存，沿用旧弹药组件的位置和布局文件。 */
public final class WeaponPanelOptions {
    public enum Aim { FADE, SHRINK, AVOID, HOST }
    public enum Field { NAME, ICON, AMMO, RESERVE, MODE, RELOAD, WARNING, ATTACHMENTS, BALLISTICS }
    public Aim aim = Aim.AVOID;
    public boolean expanded;
    public final EnumSet<Field> fields = EnumSet.allOf(Field.class);
    public float separation = 1, walls = .7f, speed = 1;
    public int edgeColor = 0xffffff;

    public WeaponPanelOptions() { fields.remove(Field.BALLISTICS); }

    private static String key(Field field) {
        return "weapon.field." + field.name().toLowerCase(Locale.ROOT);
    }

    public void load(Properties data) {
        expanded = Boolean.parseBoolean(data.getProperty("weapon.expanded", "false"));
        try { aim = Aim.valueOf(data.getProperty("weapon.aim", "AVOID")); }
        catch (IllegalArgumentException invalid) { aim = Aim.AVOID; }
        for (var field : Field.values()) {
            if (Boolean.parseBoolean(data.getProperty(key(field), Boolean.toString(fields.contains(field)))))
                fields.add(field);
            else fields.remove(field);
        }
        separation = value(data, "weapon.separation", 1, .5f, 1.8f);
        walls = value(data, "weapon.walls", .7f, .15f, 1);
        speed = value(data, "weapon.speed", 1, .35f, 2.5f);
        try { edgeColor = Integer.parseInt(data.getProperty("weapon.edge", "ffffff"), 16) & 0xffffff; }
        catch (NumberFormatException invalid) { edgeColor = 0xffffff; }
    }

    public void save(Properties data) {
        data.setProperty("weapon.aim", aim.name());
        data.setProperty("weapon.expanded", Boolean.toString(expanded));
        for (var field : Field.values()) data.setProperty(key(field), Boolean.toString(fields.contains(field)));
        data.setProperty("weapon.separation", Float.toString(separation));
        data.setProperty("weapon.walls", Float.toString(walls));
        data.setProperty("weapon.speed", Float.toString(speed));
        data.setProperty("weapon.edge", String.format(Locale.ROOT, "%06x", edgeColor));
    }

    private static float value(Properties data, String key, float fallback, float min, float max) {
        try {
            float value = Float.parseFloat(data.getProperty(key, Float.toString(fallback)));
            if (Float.isFinite(value)) return Math.clamp(value, min, max);
        } catch (NumberFormatException invalid) {
            // 单个损坏字段回退默认，保留其余选项。
        }
        return fallback;
    }
}
