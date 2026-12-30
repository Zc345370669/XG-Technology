/*
 * AR Recon Bird | 统一模块化架构 | v0.11.2
 * 【本文件职责】导航目标存储、到达判断和安全校验；不直接改变实体位置。
 * 【扩展说明】上层命令必须先检查主人权限；未来避障、巡逻和返航独立扩展。
 */
package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.BlockGetter;

/** 每只机械鸟独立持有一个目标；只在服务端设置，NBT 恢复时校验数值。 */
public final class NavigationModule implements BirdModule {
    private static final double MAX_TARGET_DISTANCE = 256.0;
    private static final double ARRIVAL_RADIUS = 1.25;
    private Vec3 target;
    private String targetDimension;
    private boolean transientTarget;
    // 临时绕行点不写入存档：重新加载后根据实际障碍重新计算。
    private Vec3 waypoint;
    private int scanCooldown;
    // 卡住恢复仅管理局部绕行；不修改最终目标、不传送实体。
    private final StuckRecoveryTracker recovery = new StuckRecoveryTracker();
    private int recoverySide;
    private boolean stalled;
    /** 最近一次检测是否处于无法推进状态，供任务层读取。 */
    public boolean isStalled() { return stalled; }

    private static final double LOOK_AHEAD = 4.0;
    private static final double SIDE_OFFSET = 3.0;
    private static final double UP_OFFSET = 2.5;
    @Override public String id() { return "navigation"; }
    public Vec3 target() { return target; }
    public boolean hasTarget() { return target != null; }
    public void clearTarget() { target = null; targetDimension = null; transientTarget = false; waypoint = null; scanCooldown = 0; stalled = false; recoverySide = 0; recovery.reset(); }

    /** 机体被人工移动后重新探测绕行点，保留最终目标。 */
    public void resetSteering() {
        waypoint = null;
        scanCooldown = 0;
        stalled = false;
        recoverySide = 0;
        recovery.reset();
    }

    /** 当前飞行引导点。最终目标始终由 target() 返回，避免绕行时误判已抵达。 */
    public Vec3 steeringTarget() { return waypoint != null ? waypoint : target; }

    public void validateTarget(ReconBirdEntity bird) {
        if (target != null && (!canTarget(bird, target)
                || !bird.level().dimension().location().toString().equals(targetDimension))) {
            clearTarget();
            bird.setDeltaMovement(Vec3.ZERO);
        }
    }

    /**
     * 前向方块射线探测与候选绕行点筛选。
     * 仅为局部避障，不是 A* 全局寻路；无法保证复杂洞穴或封闭空间可达。
     * 限制扫描频率，避免每 Tick 多次射线造成服务器负担。
     */
    private void updateAvoidance(ReconBirdEntity bird) {
        if (target == null) { waypoint = null; return; }
        Vec3 from = bird.position().add(0, bird.getBbHeight() * 0.5, 0);
        if (waypoint != null && bird.position().distanceToSqr(waypoint) < 1.6 * 1.6) waypoint = null;
        if (scanCooldown-- > 0) return;
        scanCooldown = 5;
        Vec3 toward = (waypoint == null ? target : waypoint).subtract(bird.position());
        if (toward.lengthSqr() < 0.001) return;
        Vec3 direction = toward.normalize();
        double sensor=LOOK_AHEAD*(1+Math.min(.75,dev.arglasses.core.smart.PlayerTech.bonus(BirdCommandService.loadedOwner(bird),dev.arglasses.core.smart.PlayerTech.Module.NAVIGATION)));
        Vec3 probe=from.add(direction.scale(Math.min(sensor,toward.length())));
        if (clearPath(bird, from, probe)) {
            Vec3 goal = target.subtract(bird.position());
            if (waypoint != null && goal.lengthSqr() <= 32 * 32 && clearPath(bird, from, from.add(goal))) waypoint = null;
            stalled = false;
            return;
        }
        Vec3 side = new Vec3(-direction.z, 0, direction.x);
        if (side.lengthSqr() < 0.0001) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3[] options = {
            from.add(direction.scale(LOOK_AHEAD)).add(0, UP_OFFSET, 0),
            from.add(direction.scale(LOOK_AHEAD)).add(side.scale(SIDE_OFFSET)),
            from.add(direction.scale(LOOK_AHEAD)).add(side.scale(-SIDE_OFFSET)),
            from.add(direction.scale(LOOK_AHEAD)).add(0, -UP_OFFSET, 0),
            from.add(side.scale(1.55)).add(0,.55,0),
            from.add(side.scale(-1.55)).add(0,.55,0),
            from.subtract(direction.scale(1.3)).add(0,.75,0)
        };
        // 多次卡住时轮换候选顺序，避免永远选择同一条死路。
        for (int i = 0; i < options.length; i++) {
            int option=(i+recoverySide)%options.length;
            Vec3 candidate=options[option];
            if (candidate.y < bird.level().getMinBuildHeight() + 2
                    || candidate.y > bird.level().getMaxBuildHeight() - 2) continue;
            if (clearPath(bird,from,candidate)
                    && (option>=4 || clearPath(bird,candidate,candidate.add(direction)))) {
                waypoint = candidate.add(0, -bird.getBbHeight() * 0.5, 0);
                stalled = false;
                return;
            }
        }
        // 无可用候选时不穿墙，也不伪造可达路径；保持现有目标等待下一次扫描。
        waypoint = bird.position();
        bird.setDeltaMovement(Vec3.ZERO);
        stalled = true;
    }

    public static boolean simulatedPath(ReconBirdEntity bird, Vec3 start, Vec3 end) {
        return BlockGetter.traverseBlocks(start, end, bird,
                (entity, pos) -> isFlightChunkAvailable(entity, pos) ? null : Boolean.FALSE,
                entity -> Boolean.TRUE);
    }

    private static boolean clearPath(ReconBirdEntity bird, Vec3 start, Vec3 end) {
        double distance = start.distanceTo(end);
        if (!Double.isFinite(distance) || distance > 32.0) return false;
        Vec3 halfHeight = new Vec3(0, bird.getBbHeight() * 0.5, 0);
        return PatrolDetourPlanner.corridor(bird, start.subtract(halfHeight), end.subtract(halfHeight))
                == PatrolDetourPlanner.Status.CLEAR;
    }

    public static boolean canApplyVelocity(ReconBirdEntity bird, Vec3 velocity) {
        if (!Double.isFinite(velocity.lengthSqr()) || velocity.lengthSqr()>1024) return false;
        AABB area = bird.getBoundingBox().expandTowards(velocity);
        if (!bird.level().getWorldBorder().isWithinBounds(area)) return false;
        if (area.minY < bird.level().getMinBuildHeight() || area.maxY > bird.level().getMaxBuildHeight()) return false;
        if (dev.arglasses.compat.structure.DynamicStructures.blocks(bird,area)) return false;
        // This is called from the bird's server tick. Its current chunk is already simulated.
        int x = bird.chunkPosition().x;
        int z = bird.chunkPosition().z;
        if ((Mth.floor(area.minX) >> 4) == x && (Mth.floor(area.maxX) >> 4) == x
                && (Mth.floor(area.minZ) >> 4) == z && (Mth.floor(area.maxZ) >> 4) == z) return true;
        return isBodySweepAvailable(bird, area);
    }

    public static boolean isBodySweepAvailable(ReconBirdEntity bird, AABB area) {
        if (!(bird.level() instanceof ServerLevel level)
                || area.minY < level.getMinBuildHeight() || area.maxY > level.getMaxBuildHeight()) return false;
        int minX = Mth.floor(area.minX) >> 4;
        int maxX = Mth.floor(area.maxX) >> 4;
        int minZ = Mth.floor(area.minZ) >> 4;
        int maxZ = Mth.floor(area.maxZ) >> 4;
        int y = Mth.floor(area.minY);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!isFlightChunkAvailable(bird, new BlockPos(x << 4, y, z << 4))) return false;
            }
        }
        return true;
    }

    /** A route must remain in currently simulated chunks where the bird can keep ticking. */
    public static boolean isFlightChunkAvailable(ReconBirdEntity bird, BlockPos position) {
        return bird.level() instanceof ServerLevel level && level.isLoaded(position)
                && level.isPositionEntityTicking(position);
    }

    static boolean canTarget(ReconBirdEntity bird, Vec3 point) {
        return !bird.level().isClientSide() && valid(point)
                && point.y >= bird.level().getMinBuildHeight()
                && point.y < bird.level().getMaxBuildHeight()
                && bird.position().distanceToSqr(point) <= MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE;
    }

    /** 请求飞往目标。调用方负责身份和权限验证；本方法负责距离及数值检查。 */
    public boolean setTarget(ReconBirdEntity bird, Vec3 point) {
        if (!canTarget(bird, point)) return false;
        // 对同一个目标的定期刷新保留绕行点和扫描冷却。
        double refreshDistanceSquared = transientTarget ? 4.0 : 0.25;
        if (target == null || target.distanceToSqr(point) > refreshDistanceSquared) {
            clearTarget();
        }
        target = point;
        targetDimension = bird.level().dimension().location().toString();
        transientTarget = false;
        return true;
    }
    /** 任务产生的临时引导点在重新进入世界或部署后由任务重新计算。 */
    public void markTransientTarget() {
        transientTarget = true;
    }

    static boolean reached(ReconBirdEntity bird, Vec3 point, double radiusSquared) {
        double height = bird.getBbHeight() * 0.5;
        return bird.position().distanceToSqr(point) <= radiusSquared
                && clearPath(bird, bird.position().add(0, height, 0), point.add(0, height, 0));
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (bird.waitingForOwner()) return;
        validateTarget(bird);
        if (target != null && reached(bird, target, ARRIVAL_RADIUS * ARRIVAL_RADIUS)) {
            clearTarget();
        } else if (target != null) {
            // 每 20 Tick 检查是否有真实位移；仅在目标尚远时判断卡住。
            if (recovery.sample(bird.getX(), bird.getY(), bird.getZ(), bird.tickCount)) {
                stalled = true;
                recoverySide = (recoverySide + 1) % 4;
                waypoint = null;
                scanCooldown = 0;
            } else if (recovery.moving()) {
                stalled = false;
            }
            updateAvoidance(bird);
        }
    }
    @Override public void save(CompoundTag tag) {
        if (target == null || transientTarget) return;
        tag.putBoolean("HasTarget", true);
        if (targetDimension != null) tag.putString("Dimension", targetDimension);
        tag.putDouble("X", target.x);
        tag.putDouble("Y", target.y);
        tag.putDouble("Z", target.z);
    }
    @Override public void load(CompoundTag tag) {
        clearTarget();
        if (!tag.getBoolean("HasTarget") || !tag.contains("X", 99)
                || !tag.contains("Y", 99) || !tag.contains("Z", 99)) return;
        Vec3 restored = new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
        if (valid(restored) && tag.contains("Dimension", 8)) {
            target = restored;
            targetDimension = tag.getString("Dimension");
        }
    }
    private static boolean valid(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) < 30000000 && Math.abs(point.z) < 30000000 && Math.abs(point.y) < 4096;
    }
}
