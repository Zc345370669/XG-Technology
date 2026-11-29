package dev.arglasses.compat.mixin;

import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.compat.CustomHudOwnership;
import dev.arglasses.ui.ClientEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/* Optional, narrow hooks for CustomHUD's 0.0.1-test client modules. */
@Pseudo
@Mixin(targets = "com.customhud.client.HotbarModule", remap = false)
abstract class HotbarMixin {
    @Inject(method = "replacesVanilla", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredHotbar(CallbackInfoReturnable<Boolean> callback) {
        if (CustomHudOwnership.owner(Feature.HOTBAR)) callback.setReturnValue(false);
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.PlayerHealthModule", remap = false)
abstract class PlayerHealthMixin {
    @Inject(method = "visible", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredHealth(Minecraft client, CallbackInfoReturnable<Boolean> callback) {
        if (CustomHudOwnership.owner(Feature.HEALTH)) callback.setReturnValue(false);
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.fps.FpsHudModule", remap = false)
abstract class FpsVitalsMixin {
    @Inject(method = "drawStatusPart", at = @At("HEAD"), cancellable = true, require = 0)
    private static void arglasses$preferredVital(GuiGraphics graphics, String id, Runnable draw, CallbackInfo callback) {
        if (CustomHudOwnership.vital(id)) callback.cancel();
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.tps.GunHudPresentation", remap = false)
abstract class CustomGunPanelMixin {
    @Inject(method = "renderFirstPerson", at = @At("HEAD"), cancellable = true, require = 0)
    private static void arglasses$personalWeapon(GuiGraphics graphics, Minecraft client,
                                                @Coerce Object snapshot, boolean preview, CallbackInfo callback) {
        if (!preview && ClientEvents.personalHudHidden()) callback.cancel();
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.fps.FpsEffectsModule", remap = false)
abstract class EffectsMixin {
    @Inject(method = "replacesVanilla", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$vanillaEffects(Minecraft client, CallbackInfoReturnable<Boolean> callback) {
        if (CustomHudOwnership.owner(Feature.EFFECTS)) callback.setReturnValue(false);
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredEffects(GuiGraphics graphics, Minecraft client, float partial, CallbackInfo callback) {
        if (CustomHudOwnership.owner(Feature.EFFECTS)) callback.cancel();
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.BossHealthModule", remap = false)
abstract class BossMixin {
    @Inject(method = "replacesVanilla", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$vanillaBosses(Minecraft client, CallbackInfoReturnable<Boolean> callback) {
        if (CustomHudOwnership.owner(Feature.BOSS)) callback.setReturnValue(false);
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredBosses(GuiGraphics graphics, Minecraft client, float partial, CallbackInfo callback) {
        if (CustomHudOwnership.owner(Feature.BOSS)) callback.cancel();
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.fps.MobHealthModule", remap = false)
abstract class MobHealthMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredMobHealth(GuiGraphics graphics, Minecraft client, float partial, CallbackInfo callback) {
        if (CustomHudOwnership.owner(Feature.MOB_BARS)) callback.cancel();
    }
}

@Pseudo
@Mixin(targets = "com.customhud.client.fps.FpsDamageNumbersModule", remap = false)
abstract class DamageNumbersMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void arglasses$preferredNumbers(GuiGraphics graphics, Minecraft client, float partial, CallbackInfo callback) {
        if (CustomHudOwnership.owner(Feature.DAMAGE)) callback.cancel();
    }
}
