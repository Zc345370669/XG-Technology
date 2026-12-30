package dev.arglasses.storage.mixin;

import dev.arglasses.warehouse.WarehouseRecovery;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 保持恢复标记直到正常关档写入完成。 */
@Mixin(MinecraftServer.class)
abstract class WarehouseShutdown {
    @Inject(method = "stopServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;close()V"))
    private void arglasses$closeWarehouseRecovery(CallbackInfo callback) {
        WarehouseRecovery.shutdown((MinecraftServer) (Object) this);
    }

    @Inject(method = "stopServer", at = @At(value = "INVOKE",
            target = "Lorg/slf4j/Logger;error(Ljava/lang/String;Ljava/lang/Throwable;)V", ordinal = 0))
    private void arglasses$warehouseLevelCloseFailed(CallbackInfo callback) {
        WarehouseRecovery.saveFailure((MinecraftServer) (Object) this);
    }
}
