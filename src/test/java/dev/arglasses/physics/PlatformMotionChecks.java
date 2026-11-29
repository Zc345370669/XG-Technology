package dev.arglasses.physics;

import dev.arglasses.api.MovingPlatformPhysics.Hardpoint;
import dev.arglasses.api.MovingPlatformPhysics.Inheritance;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class PlatformMotionChecks {
    private PlatformMotionChecks() {}

    /** 合成姿态仅用于测试，比较刚体的挂载速度和武器的继承策略。 */
    public static void run() {
        var x = new Vec3(1, 0, 0);
        var y = new Vec3(0, 1, 0);
        var z = new Vec3(0, 0, 1);
        var old = new PlatformMotion.Frame(Vec3.ZERO, x, y, z);
        var current = new PlatformMotion.Frame(new Vec3(3, 0, 0), z.scale(-1), y, x);
        var pose = PlatformMotion.pose(Level.OVERWORLD, old, current);
        if (pose.angular().distanceTo(y.scale(Math.PI / 2)) > 1e-8)
            throw new AssertionError("旋转轴或角速度错误");
        if (new Hardpoint(pose, x, z, Inheritance.NONE).inheritedVelocity().lengthSqr() != 0)
            throw new AssertionError("错误地继承了平台运动");
        if (new Hardpoint(pose, x, z, Inheritance.AT_MUZZLE).inheritedVelocity().distanceTo(new Vec3(3 - Math.PI / 2, 0, 0)) > 1e-8)
            throw new AssertionError("炮口速度错误");
        System.out.println("PASS phase19 platform angular velocity and explicit muzzle inheritance");
    }
}
