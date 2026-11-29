package dev.arglasses.ui;

import com.mojang.math.Axis;
import dev.arglasses.display.AmmoActivity;
import dev.arglasses.display.AmmoMotion;
import dev.arglasses.display.AmmoOptions;
import dev.arglasses.display.AmmoOptions.Parameter;
import dev.arglasses.hologram.ProjectionFeedback;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.joml.Vector2f;

/** 枪械接管与原布局编辑器共用极简数字和投影动画。 */
final class StackedAmmoHud {
    private static final Vector2f FIT = new Vector2f();
    private static final float[] RING_X = new float[12], RING_Y = new float[12];

    static {
        for (int i = 0; i < RING_X.length; i++) {
            RING_X[i] = (float)Math.cos(i * Math.PI / 6);
            RING_Y[i] = (float)Math.sin(i * Math.PI / 6);
        }
    }

    private StackedAmmoHud() {}

    /** 在低透明度或数据缺失时保留宿主显示。无弹匣枪械只绘制真实库存。 */
    static boolean draw(GuiGraphics g, LayoutSettings.Transform style, AmmoMotion motion, long now,
                        int count, int max, float scopeScale, float alpha, boolean warning) {
        return draw(g, style, motion, now, count, max, scopeScale, alpha, warning, null, null);
    }

    /** 宿主明确声明无限供弹时只绘制上行符号。 */
    static boolean draw(GuiGraphics g, LayoutSettings.Transform style, AmmoMotion motion, long now,
                        int count, int max, float scopeScale, float alpha, boolean warning, String specialCount, String reserve) {
        if (count < 0 || !style.visible() || HologramPalette.opacity() * style.opacity() * alpha < .15f) return false;
        var settings = ClientEvents.projection();
        var plane = ProjectionFeedback.pose(style, .32f).plane(g.guiWidth() * .5f + WeaponEffectsHud.ammoOffset() + style.x(),
                g.guiHeight() * .5f - 5 + style.y(), style.depth(), style.scale() * scopeScale,
                style.pitch(), style.yaw(), style.roll(), 420, 86, style.perspective())
                .fitBounds(-18, -14, reserve != null && motion.reserveAlpha(now) > .02f ? 64 : 18, 28, 0, g.guiWidth(), g.guiHeight(), 4, FIT);
        float strength = style.animated() && settings.ammoAnimation ? settings.motionProfile.multiplier * style.animationStrength() : 0;
        HologramRenderer.projectLocal(g, plane, 1, 0, () -> {
            if (specialCount == null) content(g, style, settings.ammo, motion, now, count, max, alpha, strength, warning, reserve);
            else digits(g, specialCount, 0, settings.ammo.get(Parameter.CURRENT), 0,
                    style.argb(alpha, 0x67edff), settings.ammo.get(Parameter.SHADOW));
        });
        return true;
    }

    static void content(GuiGraphics g, LayoutSettings.Transform style, AmmoOptions options, AmmoMotion motion,
                        long now, int count, int max, float alpha, float strength, boolean warnings) {
        content(g, style, options, motion, now, count, max, alpha, strength, warnings, null);
    }

    private static void content(GuiGraphics g, LayoutSettings.Transform style, AmmoOptions options, AmmoMotion motion,
                                long now, int count, int max, float alpha, float strength, boolean warnings, String reserve) {
        var frame = motion.frame(now, options.get(Parameter.DURATION), options.get(Parameter.RECOVERY));
        float fire = frame.recoil() * options.get(Parameter.FIRE) * strength;
        float special = frame.milestone() * options.get(Parameter.MILESTONE) * strength;
        float reload = frame.loaded() * strength;
        float jump = (-fire - special * 1.65f - reload * .24f) * options.get(Parameter.JUMP);
        float scale = Math.clamp(1 + fire * (options.get(Parameter.FIRE_SCALE) - 1) * (1 - Math.min(1, Math.abs(special)))
                + special * (options.get(Parameter.MILESTONE_SCALE) - 1) + .08f * reload, .85f, 2.15f);
        float flash = Math.clamp(Math.abs(fire) * .45f + Math.max(0, special) * .95f + reload * .4f, 0, 1);
        int warning = warnings ? AmmoActivity.warning(count, max) : 0;
        int cyan = 0x67edff;
        int rgb = warning >= 3 ? 0xff777c : warning >= 2 ? 0xffba79 : cyan;
        float textAlpha = warning >= 2 && strength > 0 ? alpha * (.92f + .08f * (float)Math.cos(now * .011)) : alpha;
        float ring = frame.ring();
        if (strength > 0 && ring >= 0 && options.get(Parameter.MILESTONE) > 0) {
            float energy = Math.min(1, strength * options.get(Parameter.MILESTONE)) * options.get(Parameter.GLOW);
            if (energy > .01f) {
                float radius = 5 + ring * 13;
                int color = style.argb(alpha * energy * (1 - ring) * .8f, cyan);
                for (int i = 0; i < RING_X.length; i++) {
                    int x = Math.round(RING_X[i] * radius), y = Math.round(4 + RING_Y[i] * radius);
                    g.fill(x, y, x + 1 + (i % 3 == 0 ? 1 : 0), y + 1, color);
                }
            }
        }
        float reserveAlpha = motion.reserveAlpha(now);
        if (max > 0 && reserve != null && reserveAlpha > .02f) {
            String text = "/ " + reserve;
            float scaleReserve = options.get(Parameter.CAPACITY) * .83f;
            var pose = g.pose();
            pose.pushPose();
            try {
                float mainWidth = Minecraft.getInstance().font.width(countLabel(count, max)) * options.get(Parameter.CURRENT) * scale;
                pose.translate(mainWidth * .5f + Minecraft.getInstance().font.width(text) * scaleReserve * .5f
                        + options.get(Parameter.GAP), 1, 0);
                digits(g, text, 0, scaleReserve, 0, style.argb(alpha * reserveAlpha, 0x9cf8ff), options.get(Parameter.SHADOW));
            } finally { pose.popPose(); }
        }
        float trail = strength * frame.ghost() * options.get(Parameter.GHOST)
                * Math.max(options.get(Parameter.FIRE), options.get(Parameter.MILESTONE));
        if (trail > .02f && frame.previous() >= 0)
            digits(g, countLabel(frame.previous(), max), 1.5f + (1 - frame.ghost()) * 2,
                    .77f * options.get(Parameter.CURRENT), -4, style.argb(alpha * Math.min(.64f, trail), cyan), 0);
        int color = blend(rgb, 0xd6fdff, flash * options.get(Parameter.GLOW));
        digits(g, countLabel(count, max), Math.clamp(jump, -15, 3), options.get(Parameter.CURRENT) * scale,
                Math.clamp(fire * 9 + special * 15, -24, 24), style.argb(textAlpha, color), options.get(Parameter.SHADOW));
    }

    private static String countLabel(int count, int capacity) {
        return capacity >= 10 && count < 10 ? "0" + count : Integer.toString(count);
    }

    private static int blend(int from, int to, float amount) {
        return Mth.lerpInt(amount, from >> 16 & 255, to >> 16 & 255) << 16
                | Mth.lerpInt(amount, from >> 8 & 255, to >> 8 & 255) << 8
                | Mth.lerpInt(amount, from & 255, to & 255);
    }

    private static void digits(GuiGraphics g, String text, float y, float scale, float turn, int color, float shadow) {
        if (color >>> 24 < 5) return;
        var font = Minecraft.getInstance().font;
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(0, y, 0);
            pose.mulPose(Axis.YP.rotationDegrees(turn));
            pose.mulPose(Axis.ZP.rotationDegrees(turn * .33f));
            pose.scale(scale, scale, 1);
            pose.translate(-font.width(text) * .5f, 0, 0);
            if (shadow > 0) g.drawString(font, text, 1, 1, (int)((color >>> 24) * shadow) << 24 | 0x071f2b, false);
            g.drawString(font, text, 0, 0, color, false);
        } finally {
            pose.popPose();
        }
    }
}
