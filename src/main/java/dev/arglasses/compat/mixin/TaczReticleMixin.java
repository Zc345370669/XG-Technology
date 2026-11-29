package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.display.TaczFeedback;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** TaCZ 1.2.0 的普通准星纹理调用。宿主已经完成镜头、动画及换弹可见性判断。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.event.RenderCrosshairEvent", remap = false)
abstract class TaczReticleMixin {
    @Inject(method = "markHitTimestamp", at = @At("TAIL"), require = 0, remap = false)
    private static void arglasses$hit(CallbackInfo callback) { TaczFeedback.hit(); }

    @Inject(method = "markHeadShotTimestamp", at = @At("TAIL"), require = 0, remap = false)
    private static void arglasses$head(CallbackInfo callback) { TaczFeedback.headshot(); }

    @Inject(method = "resetTimestamps", at = @At("TAIL"), require = 0, remap = false)
    private static void arglasses$clear(CallbackInfo callback) { TaczFeedback.clearMarks(); }

    @Inject(method = "renderHitMarker", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void arglasses$drawHit(GuiGraphics graphics, Window window, CallbackInfo callback) {
        if (ClientEvents.replaceTaczHit(graphics, window.getGuiScaledWidth() / 2, window.getGuiScaledHeight() / 2))
            callback.cancel();
    }

    @WrapOperation(method = "renderCrosshair", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lnet/minecraft/resources/ResourceLocation;IIFFIIII)V"),
            require = 0, remap = false)
    private static void arglasses$reticle(GuiGraphics graphics, ResourceLocation texture, int x, int y,
                                          float u, float v, int width, int height, int textureWidth, int textureHeight,
                                          Operation<Void> host) {
        if (!ClientEvents.replaceTaczReticle(graphics, texture, x + width / 2, y + height / 2)) {
            host.call(graphics, texture, x, y, u, v, width, height, textureWidth, textureHeight);
        }
    }
}
