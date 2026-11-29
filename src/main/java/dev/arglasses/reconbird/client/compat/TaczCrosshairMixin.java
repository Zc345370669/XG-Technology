package dev.arglasses.reconbird.client.compat;

import dev.arglasses.reconbird.client.BirdCameraView;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TaCZ may draw its reticle even when the vanilla layer event has been cancelled. */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.event.RenderCrosshairEvent", remap = false)
public abstract class TaczCrosshairMixin {
    @Inject(method = "onRenderCrosshair", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void arreconbird$hideGunReticle(RenderGuiLayerEvent.Pre event, CallbackInfo callback) {
        if (BirdCameraView.hasBirdCamera(Minecraft.getInstance())) callback.cancel();
    }
}
