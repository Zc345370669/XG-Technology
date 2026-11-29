package dev.arglasses.scan;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;

public final class TargetScanner {
    private TargetScanner() {}

    public static Component details(Targets.Observation target, int level, boolean showHealth) {
        var status = Component.empty()
                .append(Component.translatable("scan.arglasses.kind." + target.kind.name().toLowerCase(java.util.Locale.ROOT)))
                .append(" · ").append(Component.translatable("scan.arglasses.distance",Math.round(target.distance())));
        if (Targets.locked(target)) status.append(" · ").append(Component.translatable("scan.arglasses.locked"));
        else if (Targets.scanned(target)) status.append(" · ").append(Component.translatable("scan.arglasses.found"));
        if (showHealth && target.maxHealth() > 0) status.append(" · " + Math.round(target.health()) + "/" + Math.round(target.maxHealth()));
        if (!target.entity.getType().getDescription().getString().equals(target.entity.getDisplayName().getString())) {
            status.append(" · ").append(target.entity.getType().getDescription());
        }
        if (target.entity instanceof LivingEntity living && (level == 0 || level >= 3)) {
            var active = effects(living);
            if (!active.getString().isEmpty()) status.append(" · ").append(active);
        }
        return status;
    }

    public static void panel(GuiGraphics g, Transform transform, Component name, float health, float max) {
        panel(g, transform, name, health, max, Component.empty());
    }

    public static Component effects(LivingEntity entity) {
        var status = Component.empty();
        if (entity instanceof net.minecraft.world.entity.player.Player) return status;
        int shown = 0;
        for (var effect : entity.getActiveEffects()) {
            if (!effect.isVisible()) continue;
            if (shown++ > 0) status.append(" · ");
            status.append(Component.translatable(effect.getDescriptionId()));
            if (shown == 2) break;
        }
        return status;
    }

    public static void panel(GuiGraphics g, Transform transform, Component name, float health, float max, Component status) {
        if (!transform.visible()) return;
        HologramRenderer.screen(g, transform.panel(), () -> {

            float fraction = max > 0 ? Math.clamp(health / max, 0, 1) : 0;
            Minecraft mc = Minecraft.getInstance();
            int width = Math.clamp(Math.max(mc.font.width(name), mc.font.width(status)) + 12, 96, 190);
            HologramRenderer.surface(g, -width / 2, -3, width, status.getString().isEmpty() ? 17 : 30,
                    transform.tinted(0x4deafa), transform.opacity(), transform.background(), transform.glow(), transform.scan(), 13);
            if (max > 0) g.fill(-47, 12, -47 + Math.round(94 * fraction), 13, transform.argb(transform.border(), 0x46e2e8));
            g.drawCenteredString(mc.font, name, 0, 0, transform.argb(1, 0xb9faff));
            if (!status.getString().isEmpty()) g.drawCenteredString(mc.font, mc.font.plainSubstrByWidth(status.getString(), width - 8),
                    0, 16, transform.argb(.8f, 0xc6e6a3));
        });
    }

}
