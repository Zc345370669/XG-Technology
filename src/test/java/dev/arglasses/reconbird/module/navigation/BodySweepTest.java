package dev.arglasses.reconbird.module.navigation;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Checks continuous sweep geometry with Minecraft's AABB and segment clipping. */
public final class BodySweepTest {
    public static void main(String[] args) {
        Vec3 start = Vec3.ZERO;
        Vec3 end = new Vec3(3, 0, 0);
        AABB body = new AABB(-0.325, 0, -0.325, 0.325, 0.8, 0.325);
        check(new AABB(1.13, 0.1, 0.30, 1.14, 0.7, 1), body, start, end, true);
        check(new AABB(1.13, 0.1, 0.33, 1.14, 0.7, 1), body, start, end, false);
        check(new AABB(-1, -1, -1, 4, 0, 1), body, start, end, false);
        check(new AABB(0.05, 0.2, -0.1, 0.2, 0.5, 0.1), body, start, end, true);
        check(new AABB(1, 0.9, -1, 2, 1, 1), body, start, new Vec3(3, 1, 0), true);
        check(new AABB(2.5, 0, 0, 3, 1, 0.3), body, start, new Vec3(3, 0, 3), false);
        System.out.println("BodySweepTest: PASS (thin edge, gap, floor contact, overlap, overhead, diagonal clearance)");
    }

    private static void check(AABB obstacle, AABB body, Vec3 start, Vec3 end, boolean expected) {
        if (PatrolDetourPlanner.blocksMovement(obstacle, body, start, end) != expected) {
            throw new AssertionError("Unexpected sweep against " + obstacle);
        }
    }
}
