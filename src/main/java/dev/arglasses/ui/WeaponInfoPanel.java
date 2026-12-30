package dev.arglasses.ui;

import dev.arglasses.display.AmmoActivity;
import dev.arglasses.display.TaczPanelSource.Reading;
import dev.arglasses.display.WeaponHudMotion;
import dev.arglasses.display.WeaponPanelOptions;
import dev.arglasses.display.WeaponPanelOptions.Field;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

/** 武器信息面板的实机与编辑器渲染，共用三维材质、布局和动画轨迹。 */
final class WeaponInfoPanel {
    private static final int WIDTH = 136, HEIGHT = 56;
    private static final Vector2f FIT = new Vector2f();

    private WeaponInfoPanel() {}

    /** 以布局所选位置为基准腾出瞄具中心空间，每帧检查投影后的边界。 */
    static boolean draw(GuiGraphics g, LayoutSettings.Transform style, Reading weapon, WeaponPanelOptions options,
                        WeaponHudMotion.Frame frame, float stockHeat, int kills, float swayX, float swayY) {
        if (!style.visible() || frame.alpha() < .015f) return false;
        boolean aiming = weapon.scoped();
        if (aiming && options.aim == WeaponPanelOptions.Aim.HOST) return false;
        float scale = Math.min(style.scale() * frame.scale(), (g.guiWidth() - 8) / (float)WIDTH);
        float aimAlpha = 1;
        if (aiming) {
            if (options.aim == WeaponPanelOptions.Aim.SHRINK) scale *= .76f;
            if (options.aim == WeaponPanelOptions.Aim.FADE) aimAlpha = .62f;
        }
        float opacity = frame.alpha() * aimAlpha;
        if (scale < .35f || opacity * style.opacity() < .065f) return false;
        float x = g.guiWidth() - 12 - WIDTH * scale + style.x() + frame.x() + swayX;
        float y = g.guiHeight() - 32 - HEIGHT * scale + style.y() + frame.y() + swayY;
        if (aiming && options.aim == WeaponPanelOptions.Aim.AVOID) {
            y = Math.max(y, g.guiHeight() * .72f);
            x = Math.max(x, g.guiWidth() * .64f);
        }
        var plane = dev.arglasses.hologram.ProjectionFeedback.pose(style, .92f).plane(x, y, style.depth(), scale, style.pitch() + 4,
                        style.yaw() - 7 + frame.yaw(), style.roll() + frame.roll(), 410, 160, style.perspective())
                .fitBounds(0, 0, WIDTH, HEIGHT, 0, g.guiWidth(), g.guiHeight(), 4, FIT);
        HologramRenderer.projectLocal(g, plane, 1, 0, () ->
                HologramRenderer.material(style, () -> content(g, style, weapon, options, frame, opacity, stockHeat, kills)));
        return true;
    }

    /** 编辑器外层已应用布局和平面透视，局部只绘制内容及相同的运动。 */
    static void preview(GuiGraphics g, LayoutSettings.Transform style, Reading weapon, WeaponPanelOptions options,
                        WeaponHudMotion.Frame frame) {
        g.pose().pushPose();
        try {
            g.pose().translate(style.x() - WIDTH * style.scale() / 2 + frame.x() * .32f,
                    style.y() - HEIGHT * style.scale() / 2 + frame.y() * .32f, 0);
            g.pose().scale(style.scale() * frame.scale(), style.scale() * frame.scale(), 1);
            HologramRenderer.material(style,
                    () -> content(g, style, weapon, options, frame, frame.alpha(), weapon.heatRatio(), 0));
        } finally {
            g.pose().popPose();
        }
    }

    private static void content(GuiGraphics g, LayoutSettings.Transform style, Reading weapon,
                                WeaponPanelOptions options, WeaponHudMotion.Frame frame, float alpha,
                                float heat, int kills) {
        var fields = options.fields;
        int warning = fields.contains(Field.WARNING) ? AmmoActivity.warning(weapon.current(), weapon.inventoryFeed() ? 0 : weapon.capacity()) : 0;
        int accent = options.edgeColor == 0xffffff ? style.tinted(0x69dcec) : options.edgeColor;
        int signal = weapon.overheat() || warning >= 3 ? 0xff6a61 : warning == 2 ? 0xffba79 : accent;
        int border = style.argb(alpha * style.border() * (.62f + .38f * frame.flash()), signal);
        float depth = options.separation * (7 + 9 * frame.layers()) * style.thickness();
        HologramRenderer.cavity(g, 0, 0, WIDTH, HEIGHT, 1, depth, 4,
                style.argb(alpha * style.background() * .86f, 0x0a202d),
                style.argb(alpha * options.walls * (.30f + .30f * frame.layers()), 0x256d82),
                border, style.glow(), 0);
        // 滑动联动面沿前缘展开。清晰的中线固定，冲击主要交给分层边缘。
        HologramRenderer.energy(g, 8, 18, WIDTH - 16, 1, style.argb(alpha * .43f, accent));
        int rail = 7 + Math.round(23 * frame.layers());
        HologramRenderer.energy(g, WIDTH - rail - 7, 1, rail, 1, border);
        if (frame.sweep() >= 0 && style.scan() > 0) {
            float scanX = 6 + frame.sweep() * (WIDTH - 15);
            g.fill((int)scanX, 4, (int)scanX + 2, HEIGHT - 4,
                    style.argb(alpha * (1 - frame.sweep()) * style.scan() * .66f, 0xb3f8ff));
        }
        if (frame.flash() > .02f) {
            HologramRenderer.energy(g, 8, HEIGHT - 2, 26 + Math.round(frame.flash() * 67), 1,
                    style.argb(alpha * frame.flash(), signal));
        }

        if (fields.contains(Field.NAME)) label(g, weapon.identity().name(), 8, 6, 73, style.argb(alpha, 0xe4f9ff));
        if (fields.contains(Field.ICON) && weapon.identity().icon() != null) {
            g.setColor(1, 1, 1, alpha * style.opacity());
            try { g.blit(weapon.identity().icon(), 89, 3, 0, 0, 39, 13, 39, 13); }
            finally { g.setColor(1, 1, 1, 1); }
        }
        if (fields.contains(Field.MODE) && weapon.mode() != null && !weapon.mode().equals("UNKNOWN"))
            label(g, key("mode." + weapon.mode().toLowerCase(Locale.ROOT)), 8, 23, 40, style.argb(alpha, accent));
        if (kills > 0) label(g, key("kills", kills), 100, 23, 27, style.argb(alpha, 0xf9cf8d));
        if (fields.contains(Field.RELOAD) && weapon.reloadStage() != null) {
            reload(g, style, weapon, options, frame, alpha, accent);
        } else if (fields.contains(Field.WARNING) && weapon.current() == 0) {
            label(g, key("empty"), 48, 23, 48, style.argb(alpha, signal));
        } else if (fields.contains(Field.WARNING) && warning >= 2) {
            label(g, key("low"), 48, 23, 48, style.argb(alpha, signal));
        }

        if (weapon.reloadStage() == null && fields.contains(Field.ATTACHMENTS)
                && weapon.laser() != dev.arglasses.compat.TaczAddonLaser.Status.NONE && weapon.current()>3) {
            label(g,key(weapon.laser() == dev.arglasses.compat.TaczAddonLaser.Status.ON ? "laser_on" : "laser_off"),
                    48,23,51,style.argb(alpha,accent));
        }

        if (heat >= 0) {
            int heatColor = heat > .65f ? 0xff9873 : accent;
            int heatY = weapon.reloadStage() != null && fields.contains(Field.RELOAD) ? 45 : 35;
            label(g, key("heat", Math.round(heat * 100)), 8, heatY, 71, style.argb(alpha * .85f, heatColor));
            bar(g, 84, heatY + 4, 43, heat, style.argb(alpha * .42f, accent), style.argb(alpha, heatColor));
        } else if (weapon.reloadStage() == null && fields.contains(Field.ATTACHMENTS) && !weapon.identity().attachments().isEmpty()) {
            var first = weapon.identity().attachments().getFirst();
            int count = weapon.identity().attachments().size();
            label(g, count == 1 ? first : key("extra", first, count - 1), 8, 35, 119, style.argb(alpha * .77f, accent));
        } else if (weapon.reloadStage() == null && fields.contains(Field.BALLISTICS)) {
            var target = dev.arglasses.scan.Targets.lockedTarget();
            if (target != null) label(g, key("distance", Math.round(target.distance())), 8, 35, 119,
                    style.argb(alpha * .77f, accent));
        }
    }

    private static void reload(GuiGraphics g, LayoutSettings.Transform style, Reading weapon,
                               WeaponPanelOptions options, WeaponHudMotion.Frame frame, float alpha, int color) {
        label(g, weapon.reloadStage().endsWith("_FINISHING") ? key("finishing")
                : Component.translatable("hud.arglasses.weapon_loading"), 48, 23, 48, style.argb(alpha, color));
        if (weapon.reloadMillis() > 0) {
            label(g, Component.translatable("aim.arglasses.time_compact", weapon.reloadMillis()), 8, 35, 45,
                    style.argb(alpha * .9f, color));
        }
        if (weapon.reloadProgress() >= 0) {
            bar(g, 55, 39, 72, weapon.reloadProgress(), style.argb(alpha * .39f, color), style.argb(alpha, color));
        } else if (frame.loading() > 0) {
            // 未知进度只标识活动状态，固定线长不暗示完成百分比。
            HologramRenderer.energy(g, 100, 40, 27, 2, style.argb(alpha * frame.loading() * .75f, color));
        }
    }

    private static void bar(GuiGraphics g, int x, int y, int width, float value, int base, int ink) {
        HologramRenderer.energy(g, x, y, width, 2, base);
        int filled = Math.round(value * width);
        if (filled > 0) HologramRenderer.energy(g, x, y, filled, 2, ink);
    }

    private static Component key(String name, Object... args) { return Component.translatable("weapon.arglasses." + name, args); }

    private static void label(GuiGraphics g, Component text, int x, int y, int width, int color) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(1, width / (float)Math.max(1, font.width(text)));
        g.pose().pushPose();
        try {
            g.pose().translate(x, y + (1 - scale) * 4, 5);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, text, 0, 0, color, false);
        } finally { g.pose().popPose(); }
    }
}
