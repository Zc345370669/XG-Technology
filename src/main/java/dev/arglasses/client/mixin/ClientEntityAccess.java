package dev.arglasses.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.LevelEntityGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 通过当前客户端已有的实体索引解析 UUID，避免为一个已知目标再做区域扫描。 */
@Mixin(ClientLevel.class)
public interface ClientEntityAccess {
    @Invoker("getEntities")
    LevelEntityGetter<Entity> arglasses$entities();
}
