package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded, server-side patrol detour candidate search. This is NOT global pathfinding.
 * Every sampled volume must be in an already loaded chunk and collision-free.
 * Unknown chunks and exhausted budgets fail closed rather than claiming safety.
 */
final class PatrolDetourPlanner {
    enum Status { CLEAR, DETOUR, UNKNOWN, BLOCKED }
    record Result(Status status, Vec3 waypoint) {}
    private static final double STEP = 3.0;
    private static final double CONTACT_EPSILON = 1.0e-7;
    private static final double MAX_CHECK_DISTANCE = 96.0;

    private PatrolDetourPlanner() {}

    static Result plan(ReconBirdEntity bird, Vec3 start, Vec3 destination) {
        Status direct = corridor(bird, start, destination);
        if (direct == Status.CLEAR) return new Result(Status.CLEAR, destination);
        if (direct == Status.UNKNOWN) return new Result(Status.UNKNOWN, null);
        Vec3 heading = destination.subtract(start);
        Vec3 side = new Vec3(-heading.z, 0, heading.x);
        if (side.lengthSqr() < 1.0e-5) side = new Vec3(1, 0, 0);
        side = side.normalize();
        boolean unknown = false;
        // Ascending candidates first; lateral candidates are attempted if ascent is blocked.
        for (int lift = 3; lift <= 18; lift += 3) {
            Vec3 mid = start.lerp(destination, 0.5).add(0, lift, 0);
            Status first = corridor(bird, start, mid);
            Status second = first == Status.CLEAR ? corridor(bird, mid, destination) : first;
            if (first == Status.CLEAR && second == Status.CLEAR) return new Result(Status.DETOUR, mid);
            unknown |= first == Status.UNKNOWN || second == Status.UNKNOWN;
        }
        for (int distance = 4; distance <= 12; distance += 4) for (int sign : new int[]{1, -1}) {
            Vec3 mid = start.lerp(destination, 0.5).add(side.scale(distance * sign));
            Status first = corridor(bird, start, mid);
            Status second = first == Status.CLEAR ? corridor(bird, mid, destination) : first;
            if (first == Status.CLEAR && second == Status.CLEAR) return new Result(Status.DETOUR, mid);
            unknown |= first == Status.UNKNOWN || second == Status.UNKNOWN;
        }
        return new Result(unknown ? Status.UNKNOWN : Status.BLOCKED, null);
    }

    static Status corridor(ReconBirdEntity bird, Vec3 start, Vec3 end) {
        double length = start.distanceTo(end);
        if (!Double.isFinite(length) || length > MAX_CHECK_DISTANCE) return Status.UNKNOWN;
        int steps = Math.max(1, (int) Math.ceil(length / STEP));
        Vec3 from = start;
        for (int i = 1; i <= steps; i++) {
            Vec3 to = start.lerp(end, (double) i / steps);
            AABB body = bird.getBoundingBox().move(from.subtract(bird.position()));
            AABB area = body.expandTowards(to.subtract(from));
            if (area.minY < bird.level().getMinBuildHeight()
                    || area.maxY > bird.level().getMaxBuildHeight()
                    || !bird.level().getWorldBorder().isWithinBounds(area)) return Status.BLOCKED;
            if (!NavigationModule.isBodySweepAvailable(bird, area.inflate(CONTACT_EPSILON, 0, CONTACT_EPSILON))) {
                return Status.UNKNOWN;
            }
            if (dev.arglasses.compat.structure.DynamicStructures.blocks(bird,area)) return Status.BLOCKED;
            for (var shape : bird.level().getBlockCollisions(bird, area)) {
                for (AABB obstacle : shape.toAabbs()) {
                    if (blocksMovement(obstacle, body, from, to)) return Status.BLOCKED;
                }
            }
            for (var shape : bird.level().getEntityCollisions(bird, area)) {
                for (AABB obstacle : shape.toAabbs()) {
                    if (blocksMovement(obstacle, body, from, to)) return Status.BLOCKED;
                }
            }
            from = to;
        }
        return Status.CLEAR;
    }

    /** Expand the obstacle by the body extents, then intersect the true swept center line. */
    static boolean blocksMovement(AABB obstacle, AABB body, Vec3 from, Vec3 to) {
        AABB expanded = new AABB(
                obstacle.minX - (body.maxX - from.x) + CONTACT_EPSILON,
                obstacle.minY - (body.maxY - from.y) + CONTACT_EPSILON,
                obstacle.minZ - (body.maxZ - from.z) + CONTACT_EPSILON,
                obstacle.maxX + (from.x - body.minX) - CONTACT_EPSILON,
                obstacle.maxY + (from.y - body.minY) - CONTACT_EPSILON,
                obstacle.maxZ + (from.z - body.minZ) - CONTACT_EPSILON);
        return expanded.contains(from) || expanded.contains(to) || expanded.clip(from, to).isPresent();
    }
}
