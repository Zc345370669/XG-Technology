package dev.arglasses.reconbird.client.compat;

import dev.arglasses.reconbird.client.BirdCameraView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the CustomHUD status display and leave the mechanical-eye reticle unobstructed. */
@Pseudo
@Mixin(targets = "com.customhud.client.fps.FpsHudModule", remap = false)
public abstract class CustomHudReticleMixin {
    @Inject(method = "drawReticle", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void arreconbird$hidePlayerReticle(GuiGraphics gui, Minecraft mc, CallbackInfo callback) {
        if (BirdCameraView.hasBirdCamera(mc)) callback.cancel();
    }
}
