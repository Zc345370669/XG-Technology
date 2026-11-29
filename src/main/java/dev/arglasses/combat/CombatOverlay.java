package dev.arglasses.combat;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

public final class CombatOverlay {
    private CombatOverlay() {}

    public static void boss(GuiGraphics g, Transform transform, Component name, float progress) {
        if (!transform.visible()) return;
        HologramRenderer.screen(g, transform.panel(), () -> {
            int tint = transform.tinted(0x39daf9);
            HologramRenderer.surface(g, -73, -2, 146, 19, tint, transform.opacity(),
                    transform.background(), transform.glow(), transform.scan(), 29);
            g.drawCenteredString(Minecraft.getInstance().font, name, 0, 0, transform.argb(1, 0xbcf8ff));
            g.fill(-70, 10, 70, 15, transform.argb(transform.background() * 0.4f, 0x06425b));
            int fill = -70 + Math.round(140 * Math.clamp(progress, 0, 1));
            g.fill(-70, 11, fill, 14, transform.argb(transform.border(), 0x30ccee));
        });
    }
}
