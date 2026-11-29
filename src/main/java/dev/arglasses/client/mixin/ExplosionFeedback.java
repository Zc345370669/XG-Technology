package dev.arglasses.client.mixin;

import dev.arglasses.hologram.ProjectionFeedback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 读取已处理的实际爆炸包，只驱动客户端全息稳定器。 */
@Mixin(ClientPacketListener.class)
abstract class ExplosionFeedback {
    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void arglasses$feedback(ClientboundExplodePacket packet, CallbackInfo callback) {
        ProjectionFeedback.explosion(Minecraft.getInstance(), new Vec3(packet.getX(), packet.getY(), packet.getZ()),
                packet.getPower(), new Vec3(packet.getKnockbackX(), packet.getKnockbackY(), packet.getKnockbackZ()));
    }
}
