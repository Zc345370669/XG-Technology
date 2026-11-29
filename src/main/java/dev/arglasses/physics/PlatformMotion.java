package dev.arglasses.physics;

import dev.arglasses.api.MovingPlatformPhysics.Pose;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class PlatformMotion {
    private PlatformMotion() {}

    record Frame(Vec3 origin, Vec3 right, Vec3 up, Vec3 forward) {
        Vec3 local(Vec3 worldDirection) {
            return new Vec3(right.dot(worldDirection), up.dot(worldDirection), forward.dot(worldDirection));
        }
    }

    /** 使用相邻游戏刻的姿态差，计算世界轴上的弧度/刻；避免假定宿主速度单位。 */
    static Pose pose(ResourceKey<Level> dimension, Frame old, Frame now) {
        Vec3 axisSine = old.right.cross(now.right).add(old.up.cross(now.up))
                .add(old.forward.cross(now.forward)).scale(.5);
        double sine = axisSine.length();
        double cosine = (old.right.dot(now.right) + old.up.dot(now.up) + old.forward.dot(now.forward) - 1) * .5;
        if (sine < 1e-7 && cosine < 0) throw new IllegalArgumentException("Ambiguous rotation");
        Vec3 angular = sine < 1e-7 ? Vec3.ZERO : axisSine.scale(Math.atan2(sine, cosine) / sine);
        return new Pose(dimension, now.origin, now.right, now.up, now.forward, now.origin.subtract(old.origin), angular);
    }
}
