package dev.arglasses.storage.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.storage.Storage;
import java.util.Collection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 先让所有掉落事件监听器决定是否允许自然掉落，再移出我们的玩家附件。 */
@Mixin(LivingEntity.class)
public final class DeathDrops {
    @WrapOperation(method="dropAllDeathLoot",at=@At(value="INVOKE",
            target="Lnet/neoforged/neoforge/common/CommonHooks;onLivingDrops(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Ljava/util/Collection;Z)Z",remap=false))
    private boolean xgCommitDrops(LivingEntity entity,DamageSource damage,Collection<ItemEntity> drops,
                                  boolean recentlyHit,Operation<Boolean> hook) {
        boolean canceled=hook.call(entity,damage,drops,recentlyHit);
        if(!canceled && entity instanceof ServerPlayer player) {
            Storage.appendDeathDrops(player,drops);
            Equipment.appendDeathDrop(player,drops);
        }
        return canceled;
    }
}
