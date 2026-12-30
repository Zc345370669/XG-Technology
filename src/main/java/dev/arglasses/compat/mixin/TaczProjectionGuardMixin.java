package dev.arglasses.compat.mixin;

import dev.arglasses.arsenal.ArsenalMissions;
import dev.arglasses.arsenal.game.TaczProjection.GuardedBullet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TaCZ 自行处理碰撞。已审查的宿主方法在伤害和方块副作用之前校验投影弹丸。 */
@Pseudo
@Mixin(targets="com.tacz.guns.entity.EntityKineticBullet",remap=false)
abstract class TaczProjectionGuardMixin implements GuardedBullet {
    @Shadow(remap=false) private Vec3 startPos;
    @Shadow(remap=false) private boolean explosion;
    @Shadow(remap=false) private boolean igniteBlock;
    @Shadow(remap=false) private boolean igniteEntity;

    @Override public boolean arglasses$prepareOrigin(Vec3 origin) {
        if (explosion || igniteBlock || igniteEntity) return false;
        // 宿主以起点计算距离伤害。同步起点和位置才会使用真实飞行距离。
        startPos=origin;
        return true;
    }

    @Inject(method="onHitEntity",at=@At("HEAD"),cancellable=true,remap=false,require=1)
    private void arglasses$guardEntity(@Coerce Object hit,Vec3 from,Vec3 to,CallbackInfo callback) {
        Projectile projectile=(Projectile)(Object)this;
        if (projectile.level() instanceof ServerLevel level && ArsenalMissions.isMissionShot(projectile)
                && (!(hit instanceof EntityHitResult result) || !ArsenalMissions.allowsNativeImpact(level,projectile,result.getEntity()))) {
            projectile.discard();
            callback.cancel();
        }
    }

    @Inject(method="onHitBlock",at=@At("HEAD"),cancellable=true,remap=false,require=1)
    private void arglasses$guardBlock(BlockHitResult hit,Vec3 from,Vec3 to,CallbackInfo callback) {
        Projectile projectile=(Projectile)(Object)this;
        if (projectile.level() instanceof ServerLevel && ArsenalMissions.isMissionShot(projectile)) {
            projectile.discard();
            callback.cancel();
        }
    }
}
