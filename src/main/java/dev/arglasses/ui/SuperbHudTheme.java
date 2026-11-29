package dev.arglasses.ui;

import dev.arglasses.compat.Compatibility;
import dev.arglasses.vehicle.TakeoverSettings.Toggle;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** 仅在卓越前线一层 HUD 的同步绘制期间重用其真实提示和坐标，保持准星、镜片、操作及危险色语义。 */
public final class SuperbHudTheme {
    private static final Set<String> INSTRUMENTS = Set.of("vehicle_hud", "vehicle_main_weapon_hud", "vehicle_crosshair",
            "cross_hair", "ammo_bar", "ammo_count", "heat_bar", "armor_plate", "stamina", "kill_message");
    private static final Set<String> SEMANTIC = Set.of("vehicle_team", "iff", "gpws", "mortar_info", "type_63_info",
            "sodayo_rocket_info", "tow", "igla_9k38_hud", "javelin_hud", "spyglass_range", "drone_hud", "red_triangle");
    private static Scope active;

    private record Scope(GuiGraphics graphics, boolean instruments, int tint) {}

    private SuperbHudTheme() {}

    /** 同帧绘制域，嵌套退出和异常后恢复，宿主的着色状态始终保持原样。 */
    public static void render(ResourceLocation layer, GuiGraphics graphics, Runnable draw) {
        var previous = active;
        var mc = Minecraft.getInstance();
        String id = layer.getPath();
        boolean instruments = INSTRUMENTS.contains(id);
        boolean themed = layer.getNamespace().equals("superbwarfare") && (instruments || SEMANTIC.contains(id));
        if (themed && enabled(mc)) {
            var mounted = VehicleHud.riding(mc);
            var config = ClientEvents.projection();
            int tint = mounted == null ? config.themeAccent : config.takeover.style(mounted.kind()).color();
            active = new Scope(graphics, instruments, tint);
        } else active = null;
        try {
            draw.run();
        } finally {
            active = previous;
        }
    }

    private static boolean enabled(Minecraft mc) {
        if (mc.player == null || mc.screen != null || mc.options.hideGui || !ClientEvents.mainHudFrame(mc)
                || Compatibility.phoneActive(mc) || !ClientEvents.visible()) return false;
        var config = ClientEvents.projection().takeover;
        var reading = VehicleHud.riding(mc);
        return config.enabled(Toggle.SBW) && (reading == null || config.active(reading.kind()));
    }

    public static int text(GuiGraphics graphics, int ink) {
        var scope = active;
        return scope == null || scope.graphics() != graphics ? ink : ink(ink, scope.tint(), scope.instruments());
    }

    /** 白字与座舱仪表绿使用 AR 色。敌我识别层保持队伍色，告警、热量和锁定的红黄状态保留。 */
    public static int ink(int color, int tint, boolean instruments) {
        int rgb = color & 0xffffff;
        int r = rgb >> 16, g = rgb >> 8 & 255, b = rgb & 255;
        boolean white = Math.min(r, Math.min(g, b)) >= 150
                && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 25;
        boolean instrumentGreen = instruments && g >= 140 && g >= r + 60 && g >= b + 70;
        if (!white && !instrumentGreen) return color;
        int bright = instrumentGreen ? g : Math.max(r, Math.max(g, b));
        int favorite = white ? interpolate(tint, 0xeafcff, .52f) : tint;
        return color & 0xff000000 | (favorite >> 16 & 255) * bright / 255 << 16
                | (favorite >> 8 & 255) * bright / 255 << 8 | (favorite & 255) * bright / 255;
    }

    private static int interpolate(int low, int high, float mix) {
        int r = (int)net.minecraft.util.Mth.lerp(mix, low >> 16 & 255, high >> 16 & 255);
        int g = (int)net.minecraft.util.Mth.lerp(mix, low >> 8 & 255, high >> 8 & 255);
        int b = (int)net.minecraft.util.Mth.lerp(mix, low & 255, high & 255);
        return r << 16 | g << 8 | b;
    }
}
