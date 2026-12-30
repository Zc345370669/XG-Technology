package dev.arglasses.compat.mixin;

import dev.arglasses.arsenal.ArsenalMissions;
import dev.arglasses.arsenal.game.SuperbProjection.GuardedShell;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Superb Warfare handles its own raycasts. Reject invalid mission hits before any host effects. */
@Pseudo
@Mixin(targets="com.atsuishio.superbwarfare.entity.projectile.FastThrowableProjectile",remap=false)
abstract class SuperbProjectionGuardMixin implements GuardedShell {
    @Inject(method="onHit",at=@At("HEAD"),cancellable=true,remap=false,require=1)
    private void arglasses$verifyImpact(HitResult hit,CallbackInfo callback) {
        var projectile=(Projectile)(Object)this;
        if (projectile.level() instanceof ServerLevel level && ArsenalMissions.isMissionShot(projectile)
                && !ArsenalMissions.allowsVehicleImpact(level,projectile,hit)) {
            projectile.discard();
            callback.cancel();
        }
    }
}
