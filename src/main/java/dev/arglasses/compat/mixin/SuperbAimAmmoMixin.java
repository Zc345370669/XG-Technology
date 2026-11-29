package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.ui.VehicleHud;
import dev.arglasses.ui.HostGuidance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 唯一目标是宿主独立的弹药文字函数。父层里的瞄具、锁定、准心和告警照常执行。 */
@Pseudo
@Mixin(targets="com.atsuishio.superbwarfare.client.overlay.VehicleMainWeaponHudOverlay",remap=false)
abstract class SuperbAimAmmoMixin {
    @Inject(method="renderWeaponInfoFirst",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private static void arglasses$firstAmmo(GuiGraphics g,@Coerce Object vehicle,Player player,@Coerce Object data,
                                              Font font,int width,int height,int color,CallbackInfo ci){
        if(VehicleHud.consumeAimAmmo(g,vehicle))ci.cancel();
    }

    /** 直供弹的宿主已经算出当前弹种与数量，直接复用其独立文字，不假定存在弹匣。 */
    @WrapOperation(method="renderWeaponInfoFirst", at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I"),
            require=0, remap=false)
    private static int arglasses$feedText(GuiGraphics g, Font font, Component hostText, int x, int y, int color, boolean shadow, Operation<Integer> host) {
        if (VehicleHud.replaceDirectFeedText(g, font, hostText, x, y, color)) return x + font.width(hostText);
        return host.call(g, font, hostText, x, y, color, shadow);
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/data/gun/SeekWeaponInfo;getSeekTime()I"), require = 0)
    private int arglasses$seekDuration(@Coerce Object weapon, Operation<Integer> host) {
        int duration = host.call(weapon);
        HostGuidance.captureDuration(duration);
        return duration;
    }

    @WrapOperation(method = "render", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETSTATIC,
            target = "Lcom/atsuishio/superbwarfare/event/ClientEventHandler;seekingTimeVehicle:I"), require = 0)
    private int arglasses$seekProgress(Operation<Integer> host) {
        int elapsed = host.call();
        HostGuidance.captureElapsed(elapsed);
        return elapsed;
    }

    // Both entity paths read the same target variable for name/distance immediately before the box.
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDisplayName()Lnet/minecraft/network/chat/Component;"), require = 0)
    private Component arglasses$guidanceEntity(net.minecraft.world.entity.Entity entity, Operation<Component> host) {
        HostGuidance.captureEntity(entity);
        return host.call(entity);
    }

    @WrapOperation(method = "render", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETSTATIC,
            target = "Lcom/atsuishio/superbwarfare/event/ClientEventHandler;lockingPosVehicle:Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private net.minecraft.world.phys.Vec3 arglasses$guidanceBlock(Operation<net.minecraft.world.phys.Vec3> host) {
        var pos = host.call();
        HostGuidance.captureBlock(pos);
        return pos;
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/client/RenderHelper;preciseBlitWithColor(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFI)V"),
            require = 0)
    private void arglasses$guidance(GuiGraphics g, ResourceLocation texture, float x, float y,
                                    float u, float v, float w, float h, float tw, float th, int ink, Operation<Void> host) {
        if (!HostGuidance.frame(g, texture, x, y, u, v, w, h, tw, th))
            host.call(g, texture, x, y, u, v, w, h, tw, th, ink);
    }

    @Inject(method={"renderWeaponInfoThird","renderWeaponInfoThirdAir"},at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private static void arglasses$thirdAmmo(GuiGraphics g,@Coerce Object vehicle,Player player,@Coerce Object data,
                                              Font font,CallbackInfo ci){
        if(VehicleHud.consumeAimAmmo(g,vehicle))ci.cancel();
    }
}
