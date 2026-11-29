package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.ui.VehicleHud;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 精确绑定基础层的武器栏。宿主瞄准、目标锁、座位、速度与告警方法原样执行。 */
@Pseudo
@Mixin(targets="com.atsuishio.superbwarfare.client.overlay.VehicleHudOverlay",remap=false)
abstract class SuperbVehicleStripMixin {
    // Fourth renderNumber call is the direct-feed active slot. All selection icons and input hints stay native.
    @WrapOperation(method = "renderWeaponInfo", at = @At(value = "INVOKE", ordinal = 3,
            target = "Lcom/atsuishio/superbwarfare/client/overlay/VehicleHudOverlay;renderNumber(Lnet/minecraft/client/gui/GuiGraphics;IZFFF)V"),
            require = 0)
    private void arglasses$directDigits(@Coerce Object overlay, GuiGraphics g, int count, boolean energy,
                                       float x, float y, float size, Operation<Void> host) {
        if (!VehicleHud.duplicateStripDigits(g, count, energy)) host.call(overlay, g, count, energy, x, y, size);
    }

    // The first three source calls are the energy icon, frame and fill. Hull and the DNV jump bar remain separate.
    @WrapOperation(method = "render", at = {
            @At(value = "INVOKE", ordinal = 0, target = ENERGY_BLIT),
            @At(value = "INVOKE", ordinal = 1, target = ENERGY_BLIT),
            @At(value = "INVOKE", ordinal = 2, target = ENERGY_BLIT)
    }, require = 0)
    private void arglasses$energy(GuiGraphics g, ResourceLocation texture, float x, float y, float z,
                                 float u, float v, float w, float h, float tw, float th, Operation<Void> host) {
        if (!VehicleHud.duplicateEnergy(g)) host.call(g, texture, x, y, z, u, v, w, h, tw, th);
    }

    @WrapOperation(method = "render", at = {
            @At(value = "INVOKE", ordinal = 3, target = ENERGY_BLIT),
            @At(value = "INVOKE", ordinal = 4, target = ENERGY_BLIT),
            @At(value = "INVOKE", ordinal = 5, target = ENERGY_BLIT)
    }, require = 0)
    private void arglasses$hull(GuiGraphics g, ResourceLocation texture, float x, float y, float z,
                               float u, float v, float w, float h, float tw, float th, Operation<Void> host) {
        if (!VehicleHud.duplicateHull(g)) host.call(g, texture, x, y, z, u, v, w, h, tw, th);
    }

    @Inject(method="renderSpeedInfo",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void arglasses$speed(GuiGraphics g,@Coerce Object mount,int w,int h,float partial,int armorOffset,CallbackInfo ci) {
        if(VehicleHud.duplicateSpeed(g,mount))ci.cancel();
    }

    private static final String ENERGY_BLIT = "Lcom/atsuishio/superbwarfare/client/RenderHelper;preciseBlit(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFF)V";

    @Inject(method="renderWeaponInfo",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void arglasses$afterSuccessfulPanel(GuiGraphics graphics,@Coerce Object mount,int width,int height,CallbackInfo ci){
        if(VehicleHud.consumeSlotStrip(graphics,mount))ci.cancel();
    }
}
