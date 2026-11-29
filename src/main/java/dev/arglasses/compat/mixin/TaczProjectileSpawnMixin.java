package dev.arglasses.compat.mixin;

import dev.arglasses.compat.firearm.TaczProjectileSamples;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 复杂实体的真实弹道字段在加入世界后才同步，此处在解码完成后读取。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
abstract class TaczProjectileSpawnMixin {
    @Inject(method = "readSpawnData", at = @At("TAIL"), remap = false, require = 0)
    private void arglasses$sample(RegistryFriendlyByteBuf input, CallbackInfo callback) {
        TaczProjectileSamples.capture((Projectile)(Object)this);
    }
}
