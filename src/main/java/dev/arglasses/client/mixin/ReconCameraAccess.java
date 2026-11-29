package dev.arglasses.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 只供机械鸟离屏相机初始化。此路径无需派发玩家主视口的角度事件。 */
@Mixin(Camera.class)
public interface ReconCameraAccess {
    @Invoker("setRotation") void arglasses$rotation(float yaw, float pitch, float roll);
    @Invoker("setPosition") void arglasses$position(net.minecraft.world.phys.Vec3 position);
    @Accessor("initialized") void arglasses$setInitialized(boolean value);
    @Accessor("level") void arglasses$setLevel(BlockGetter level);
    @Accessor("entity") void arglasses$setEntity(Entity entity);
    @Accessor("detached") void arglasses$setDetached(boolean value);
    @Accessor("partialTickTime") void arglasses$setPartialTickTime(float value);
}
