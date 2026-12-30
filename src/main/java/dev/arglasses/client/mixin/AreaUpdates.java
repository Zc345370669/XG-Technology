package dev.arglasses.client.mixin;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ClientLevel.class)
abstract class AreaUpdates {
    @Inject(method="sendBlockUpdated",at=@At("TAIL"))
    private void xgChanged(BlockPos pos, BlockState old, BlockState next, int flags, CallbackInfo ci){
        dev.arglasses.arsenal.client.AreaFilm.changed((ClientLevel)(Object)this,pos);
        dev.arglasses.sandbox.TableScene.change((ClientLevel)(Object)this,pos);
    }
}
