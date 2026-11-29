package dev.arglasses.physics;

import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 某个已识别弹丸的环境修正。载具移动、姿态或模拟空间的名称不构成受力变化。
 * 若提供方无法确认该弹丸及整段预测适用的受力，返回空值。
 */
@FunctionalInterface
public interface PhysicsEnvironmentAdapter {
    record Context(Level world, BallisticPredictor.Source source, ResourceLocation projectile, Vec3 launchPoint) {}

    /** 块/刻平方的垂直重力及每刻速度保留率。 */
    record Forces(double gravity, double retention) {}

    Optional<Forces> projectileForces(Context context);
}
