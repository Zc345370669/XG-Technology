package dev.arglasses.ui;

import dev.arglasses.display.WeaponReadout;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramRenderer.Panel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 基础准星、弹药及危险提示。准星始终以真正的准星中心为原点。 */
final class HudReadouts {
    private HudReadouts() {}

    static void crosshair(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style) {
        HologramRenderer.screen(g, new Panel(g.guiWidth() / 2, g.guiHeight() / 2, 0, 0, 0, 0, style.scale()), () -> {
            int lines = style.argb(1, 0xffffff);
            float charge=mc.player.isUsingItem() && mc.player.getUseItem().is(net.minecraft.world.item.Items.BOW)
                    ? net.minecraft.world.item.BowItem.getPowerForTime(mc.player.getTicksUsingItem()) : 0;
            float motion=ClientEvents.projection().motionProfile.multiplier;
            int gap=motion>0 && style.animated()?Math.round((1-charge)*Math.min(2,motion)*.9f):0;
            var feedback = dev.arglasses.hologram.ProjectionFeedback.pose(style, .3f);
            gap += Math.min(3, Math.round(Math.abs(feedback.x()) * .3f + feedback.surge() * 3));
            g.fill(-8-gap,0,-3-gap,1,lines);
            g.fill(4+gap,0,9+gap,1,lines);
            g.fill(0,-8-gap,1,-3-gap,lines);
            g.fill(0,4+gap,1,9+gap,lines);
            g.fill(0,0,1,1,lines);
            if (mc.options.attackIndicator().get() == net.minecraft.client.AttackIndicatorStatus.CROSSHAIR) {
                float progress = mc.player.getAttackStrengthScale(0);
                if (progress < 1) {
                    g.fill(-6, 11, 7, 13, style.argb(.55f, HologramPalette.GLASS));
                    g.fill(-6, 11, -6 + Math.round(13 * progress), 12, lines);
                }
            }
        });
    }

    static void reticle(GuiGraphics g, LayoutSettings.Transform style, int x, int y) {
        // 直接使用已核对的宿主锚点，投影惯性不会移动准星。
        int ink = (Math.round(style.opacity() * 255) << 24) | 0x00ffffff;
        var feedback = dev.arglasses.hologram.ProjectionFeedback.pose(style, .22f);
        int size = Math.clamp(Math.round(style.scale() * 5 + Math.abs(feedback.y()) * .4f), 3, 8);
        g.fill(x-size, y, x-2, y+1, ink);
        g.fill(x+3, y, x+size+1, y+1, ink);
        g.fill(x, y-size, x+1, y-2, ink);
        g.fill(x, y+3, x+1, y+size+1, ink);
        g.fill(x, y, x+1, y+1, ink);
    }

    static void ammo(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style, WeaponReadout.Ammo ammo) {
        if (ammo == null) return;
        int left = g.guiWidth() / 2 + 15, top = g.guiHeight() / 2 + 44;
        // TaCZ 的原生弹药层仍持有数量显示，AR 面板只补充已校验的武器状态。
        String mode = ammo.mode();
        String state = ammo.reloading() ? Component.translatable("hud.arglasses.weapon_loading").getString()
                : mode == null || mode.equals("UNKNOWN") ? "" : mode;
        if (ammo.scoped()) {
            String zoom = String.format(java.util.Locale.ROOT,"%.1f×",ammo.magnification());
            state = state.isEmpty() ? zoom : state + " · " + zoom;
        }
        if (ammo.gun() && state.isEmpty()) return;
        String title = ammo.gun() ? state : Component.translatable(ammo.loaded()
                ? "hud.arglasses.loaded" : "hud.arglasses.arrows").getString();
        String amount = ammo.amount() < 0 ? "∞" : Integer.toString(ammo.amount());
        HologramRenderer.screen(g, new Panel(left, top, 0, 0, 0, 0, 1), () ->
                HologramRenderer.screen(g, style.panel(), () -> {
                    HologramRenderer.surface(g, 0, 0, 94, 16, style.tinted(HologramPalette.CYAN),
                            style.opacity(), style.background(), style.glow(), style.scan(), 12);
                    g.drawString(mc.font, mc.font.plainSubstrByWidth(title,85), 4, 4,
                            style.argb(1, ammo.reloading() ? HologramPalette.WARNING : HologramPalette.ICE), false);
                    if (!ammo.gun()) {
                        g.drawString(mc.font, amount, 90 - mc.font.width(amount), 4,
                                style.argb(1, ammo.low() ? HologramPalette.WARNING : HologramPalette.ICE), false);
                    }
                }));
    }

    static void flight(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,dev.arglasses.display.MountedReadout.Reading reading) {
        if(reading==null)return;
        int w=Math.min(144,g.guiWidth()/2-10), h=reading.weapon()==null?31:41;
        if(w<65)return;
        float x=Math.clamp(g.guiWidth()/2f-77-w/2f+style.x(),3,Math.max(3,g.guiWidth()-w*style.scale()-3));
        float y=Math.clamp(g.guiHeight()/2f-55-h/2f+style.y(),3,Math.max(3,g.guiHeight()-h*style.scale()-3));
        HologramRenderer.screen(g,new Panel(x,y,0,0,0,0,style.scale()),()->{
            HologramRenderer.surface(g,0,0,w,h,HologramPalette.CYAN,style.opacity(),style.background(),
                    style.glow(),style.animated()?style.scan():0,167);
            int color=style.argb(1,HologramPalette.ICE);
            String title=Component.translatable(reading.pilot()?"hud.arglasses.pilot":"hud.arglasses.passenger").getString();
            g.drawString(mc.font,title,4,3,color,false);
            String motion=String.format(java.util.Locale.ROOT,"%.1f m/s   Y %d",reading.speed(),Math.round(reading.altitude()));
            g.drawString(mc.font,motion,4,12,color,false);
            String orientation=String.format(java.util.Locale.ROOT,"%03d°   P %+d°",Math.round(reading.yaw())%360,Math.round(reading.pitch()));
            if(reading.roll()!=null)orientation+=String.format(java.util.Locale.ROOT,"   R %+d°",Math.round(reading.roll()));
            g.drawString(mc.font,mc.font.plainSubstrByWidth(orientation,w-8),4,21,style.argb(.92f,HologramPalette.CYAN),false);
            if(reading.weapon()!=null)g.drawString(mc.font,mc.font.plainSubstrByWidth(reading.weapon(),w-8),4,30,color,false);
        });
    }

    /** 多条警告作为同一面板避让，测量和绘制共用宽高。 */
    static int warningWidth(GuiGraphics g, Minecraft mc, java.util.List<Component> warnings) {
        int width = 80;
        for (var warning : warnings) width = Math.max(width, mc.font.width(warning) + 14);
        return Math.max(12, Math.min(g.guiWidth() - 8, width));
    }

    static void warning(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style, java.util.List<Component> warnings) {
        if (warnings.isEmpty()) return;
        int width = warningWidth(g, mc, warnings);
        int height = warnings.size() * 14 + 1;
        HologramRenderer.screen(g, new Panel((g.guiWidth() - width) / 2f, g.guiHeight() / 2f - 72, 0, 0, 0, 0, 1), () ->
                HologramRenderer.screen(g, style.panel(), () -> {
                    HologramRenderer.surface(g, 0, 0, width, height, HologramPalette.WARNING, style.opacity(),
                            style.background(), style.glow(), 0, 95);
                    for (int i = 0; i < warnings.size(); i++) {
                        var visual = mc.font.substrByWidth(warnings.get(i), width - 8);
                        g.drawCenteredString(mc.font, visual.getString(), width / 2, 3 + i * 14,
                                style.argb(ClientEvents.projection().warningAlpha, HologramPalette.WARNING));
                    }
                }));
    }
}
