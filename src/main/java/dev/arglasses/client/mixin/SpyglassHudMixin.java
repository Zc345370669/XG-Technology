package dev.arglasses.client.mixin;

import dev.arglasses.client.optic.OpticHud;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 获取原版当前帧的镜片缩放和 GUI 尺寸，避免在望远镜过渡期把测距画到黑边。 */
@Mixin(Gui.class)
abstract class SpyglassHudMixin {
    @Inject(method = "renderSpyglassOverlay", at = @At("HEAD"))
    private void arglasses$aperture(GuiGraphics graphics, float scale, CallbackInfo callback) {
        OpticHud.spyglass(scale, graphics.guiWidth(), graphics.guiHeight());
    }
}
