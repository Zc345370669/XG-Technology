package dev.arglasses.arsenal.game;

import dev.arglasses.arsenal.ArsenalPlan;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

/** 外部模组的服务端能力。适配器只能准备未加入世界的原生弹丸，不创建载具和持枪者。 */
public interface ProjectionAdapter {
    record Weapon(ArsenalPlan.Content content, int cooldown, double range, int pellets) {}

    /** 重新读取宿主已加载资源；客户端声明的模型只能缩小可选集合。 */
    List<ArsenalPlan.Content> catalog(Iterable<ResourceLocation> visibleModels);

    Weapon weapon(ResourceLocation id);

    /** 在服务器游戏线程构建一次原生发射，返回实际弹丸，入世界由任务管理器统一执行。 */
    List<Projectile> prepare(ServerPlayer owner, ResourceLocation id, Vec3 origin, Vec3 aim, UUID mission, int sequence);
}
