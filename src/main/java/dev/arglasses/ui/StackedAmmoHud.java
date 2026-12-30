package dev.arglasses.ui;

import com.mojang.math.Axis;
import dev.arglasses.display.AmmoActivity;
import dev.arglasses.display.Ammunition;
import dev.arglasses.display.AmmoMotion;
import dev.arglasses.display.AmmoOptions;
import dev.arglasses.display.ReloadReveal;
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
    private StackedAmmoHud() {}

    static boolean draw(GuiGraphics g, LayoutSettings.Transform style, AmmoMotion motion, long now,
                        Ammunition ammo, ReloadReveal reserve, int count,int max,float scopeScale,float alpha,boolean warning) {
        if (!ammo.known() || !style.visible() || HologramPalette.opacity()*style.opacity()*alpha<.15f) return false;
        SmartCore.ammoWarning(count, max, "∞".equals(ammo.reserve()) || "∞".equals(ammo.primary()));
        float expanded = reserve.step(now);
        String backup = reserve.text();
        var settings=ClientEvents.projection();
        float x=g.guiWidth()*.5f+WeaponEffectsHud.ammoOffset()+style.x(),y=g.guiHeight()*.5f-5+style.y();
        var font=Minecraft.getInstance().font;
        float factor=style.scale()*scopeScale;
        float size = settings.ammo.get(Parameter.CURRENT);
        float lowerSize = settings.ammo.reserveSize();
        float current = font.width(ammo.primary()) * size;
        float secondary = backup == null ? 0 : font.width(backup) * lowerSize;
        float lowerY = size * 11 + settings.ammo.get(Parameter.GAP);
        float upperBound = -11 * factor;
        float bottom = (size * 10 + expanded * (lowerY + lowerSize * 10 - size * 10)) * factor;
        float halfWidth = (Math.max(current, net.minecraft.util.Mth.lerp(expanded, current, secondary)) * .5f + 4) * factor;
        var box = new dev.arglasses.display.HudSpace.Rectangle(x, y + (upperBound + bottom) / 2, halfWidth, (bottom - upperBound) / 2);
        var avoid=ClientEvents.avoidExternal("ammo",g,box,true);
        float opacity = alpha * (1 - avoid.fade());
        if (HologramPalette.opacity() * style.opacity() * opacity < .15f) return false;
        var plane=ProjectionFeedback.pose(style,.32f).plane(
                x+avoid.x(),y+avoid.y(),
                style.depth(),style.scale()*scopeScale,style.pitch(),style.yaw(),style.roll(),420,86,style.perspective())
                .fitBounds(-32, -14, 32, Math.max(13, bottom / Math.max(.01f, factor)), 0, g.guiWidth(), g.guiHeight(), 4, FIT);
        float strength=style.animated()&&settings.ammoAnimation?settings.motionProfile.multiplier*style.animationStrength():0;
        HologramRenderer.projectLocal(g,plane,1,0,() -> content(g, style, settings.ammo, motion, now,
                ammo.primary(), backup, expanded, count, max, opacity, strength, warning));
        return true;
    }

    static void preview(GuiGraphics g,LayoutSettings.Transform style,AmmoOptions options,AmmoMotion motion,
                        long now,int count,int max,float alpha,float strength,boolean warnings) {
        content(g, style, options, motion, now, Integer.toString(count), "50", 1,
                count, max, alpha, strength, warnings);
    }

    private static void content(GuiGraphics g,LayoutSettings.Transform style,AmmoOptions options,AmmoMotion motion,
                                long now, String primary, String reserve, float expanded,
                                int count,int max,float alpha,float strength,boolean warnings) {
        var frame=motion.frame(now,options.get(Parameter.DURATION),options.get(Parameter.RECOVERY));
        float fire=frame.recoil()*options.get(Parameter.FIRE)*strength;
        float ten=frame.milestone()*options.get(Parameter.MILESTONE)*strength;
        float reload=frame.loaded()*strength;
        float jump=-(fire+ten*1.65f+reload*.24f)*options.get(Parameter.JUMP);
        float current=options.get(Parameter.CURRENT);
        float pulse=Math.clamp(1+fire*(options.get(Parameter.FIRE_SCALE)-1)*(1-Math.min(1,Math.abs(ten)))
                +ten*(options.get(Parameter.MILESTONE_SCALE)-1)+.08f*reload,.85f,1.9f);
        int signal=warnings?AmmoActivity.warning(count,max):0;
        int rgb=signal>=3?0xff777c:signal>=2?0xffba79:0x67edff;
        float flash=Math.clamp(Math.abs(fire)*.45f+Math.max(0,ten)*.95f+reload*.4f,0,1);
        float lowAlpha=signal>=2?alpha*(.90f+.10f*(float)Math.cos(now*.011)):alpha;
        float shadow=options.get(Parameter.SHADOW);
        digits(g, primary, Math.clamp(jump, -15, 3), current * pulse, Math.clamp(fire * 9 + ten * 15, -22, 22),
                style.argb(lowAlpha, blend(rgb, 0xd6fdff, flash * options.get(Parameter.GLOW))), shadow);
        if (reserve != null && expanded > .005f) {
            float size = options.reserveSize();
            float y = current * 11 + options.get(Parameter.GAP);
            digits(g, reserve, Mth.lerp(expanded, Math.max(1, y - 5), y), size * Mth.lerp(expanded, .82f, 1),
                    0, style.argb(alpha * expanded, 0x9cf8ff), shadow);
        }
    }

    static void compact(GuiGraphics g, Ammunition ammo, boolean reloading, int x, int y, int color) {
        if (!ammo.known()) return;
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 2);
            digits(g, ammo.primary(), 0, .65f, 0, color, 0);
            if (reloading && ammo.reserve() != null) digits(g, ammo.reserve(), 8, .48f, 0, color, 0);
        } finally { pose.popPose(); }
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
