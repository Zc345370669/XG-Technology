package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.ui.HostReticles;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** 0.8.9.2 的独立准星贴图调用。宿主继续处理镜片、锁定、弹药和击杀提示。 */
public final class SuperbReticleMixins {
    private SuperbReticleMixins() {}

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.overlay.CrossHairOverlay", remap = false)
    public abstract static class Hand {
        @WrapOperation(method = "renderGunDefaultCrosshair", at = @At(value = "INVOKE",
                target = "Lcom/atsuishio/superbwarfare/client/RenderHelper;preciseBlit(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFF)V"),
                require = 0)
        private void arglasses$center(GuiGraphics g, ResourceLocation texture, float x, float y,
                                      float u, float v, float w, float h, float tw, float th,
                                      Operation<Void> host) {
            if (!HostReticles.hand(g, texture, x + w / 2, y + h / 2))
                host.call(g, texture, x, y, u, v, w, h, tw, th);
        }
    }

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.overlay.VehicleCrosshairOverlay", remap = false)
    public abstract static class Mounted {
        @WrapOperation(method = "render", at = @At(value = "INVOKE",
                target = "Lcom/atsuishio/superbwarfare/client/RenderHelper;preciseBlitWithColor(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFI)V"),
                require = 0)
        private void arglasses$mountedReticle(GuiGraphics g, ResourceLocation texture, float x, float y,
                                              float u, float v, float w, float h, float tw, float th, int color,
                                              Operation<Void> host) {
            if (!HostReticles.mounted(g, texture, x + w / 2, y + h / 2))
                host.call(g, texture, x, y, u, v, w, h, tw, th, color);
        }
    }
}
