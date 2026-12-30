package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.arglasses.ui.ClientEvents;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 在 TaCZ 1.2.0 的同一原生层中独立保留未接管的弹药或武器状态。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.overlay.GunHudOverlay", remap = false)
abstract class TaczGunHudMixin {
    private static final String RENDER = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V";

    @WrapWithCondition(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V"), require = 0, remap = false)
    private boolean arglasses$divider(GuiGraphics g, int left, int top, int right, int bottom, int color) {
        return !ClientEvents.replacedTaczHud(g, true);
    }

    @Redirect(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I"),
            require = 0, remap = false)
    private int arglasses$ammunition(GuiGraphics g, Font font, String text, float x, float y, int color, boolean shadow) {
        return ClientEvents.replacedTaczHud(g, true) ? 0 : g.drawString(font, text, x, y, color, shadow);
    }

    @WrapWithCondition(method = RENDER, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIFFIIII)V"),
            require = 0, remap = false)
    private boolean arglasses$icons(GuiGraphics g, ResourceLocation texture, int x, int y, float u, float v,
                                   int width, int height, int textureWidth, int textureHeight) {
        return !ClientEvents.replacedTaczHud(g, false);
    }
}
