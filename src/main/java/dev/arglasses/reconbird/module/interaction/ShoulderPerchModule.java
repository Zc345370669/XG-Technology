package dev.arglasses.reconbird.module.interaction;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.core.OwnerIdentity;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/**
 * 机械鸟真实肩部附着：实体始终存在于世界，服务端每 Tick 将位置绑定至主人肩部。
 * 不使用虚假全息模型，也不调用瞬移寻路；附着前必须已经真实飞到主人附近。
 * 本阶段使用实体位置约束；更细致的碰撞和乘骑渲染仍待实机验证。
 */
public final class ShoulderPerchModule implements BirdModule {
    private static final double ATTACH_DISTANCE_SQUARED = 1.35 * 1.35;
    private static final double TRACK_DISTANCE_SQUARED = 3 * 3;
    private boolean perched;
    private boolean rightShoulder;
    private boolean pendingRestore;
    private int restoreTicks;
    @Override public String id() { return "shoulder_perch"; }
    public boolean isPerched() { return perched; }

    /** 仅允许已飞到肩部且路径无方块碰撞的机械鸟附着。 */
    public boolean attach(ReconBirdEntity bird, ServerPlayer owner) {
        if (bird.level().isClientSide() || !canPerch(bird, owner)) return false;
        Vec3 target = approachPosition(bird, owner);
        if (bird.position().distanceToSqr(target) > ATTACH_DISTANCE_SQUARED
                || !isAttachmentPathClear(bird, target)) return false;
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (flight.state() != FlightState.HOVERING || bird.onGround()) return false;
        if (!flight.requestState(FlightState.PERCHED)) return false;
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        rightShoulder = target.equals(shoulderPosition(owner, true));
        perched = true;
        bird.setNoGravity(true);
        bird.setDeltaMovement(Vec3.ZERO);
        return true;
    }

    /** 解除附着并还原普通物理，供离线、跨维度和重新起飞路径复用。 */
    public void detach(ReconBirdEntity bird) {
        if (!perched && !pendingRestore) return;
        perched = false;
        pendingRestore = false;
        bird.setNoGravity(false);
        if (bird.getBirdModules().require("flight", FlightModule.class).state() == FlightState.PERCHED)
            bird.getBirdModules().require("flight", FlightModule.class).requestState(FlightState.GROUNDED);
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (!perched && !pendingRestore) return;
        UUID id = bird.getOwnerId();
        ServerPlayer owner = id == null || bird.getServer() == null ? null
                : bird.getServer().getPlayerList().getPlayer(id);
        if (pendingRestore) {
            // 世界区块常先于玩家加载。保留原 UUID、位置和肩膀侧，等待主人出现。
            if (canPerch(bird, owner) && restoreAtOwner(bird, owner)) return;
            if (restoreTicks-- > 0) {
                bird.setNoGravity(true);
                bird.setDeltaMovement(Vec3.ZERO);
                return;
            }
            detach(bird);
            return;
        }
        if (!canPerch(bird, owner)) { detach(bird); return; }
        Vec3 target = shoulderPosition(owner, rightShoulder);
        if (bird.position().distanceToSqr(target) > TRACK_DISTANCE_SQUARED
                || !isAttachmentPathClear(bird, target)) {
            detach(bird);
            return;
        }
        bird.setDeltaMovement(Vec3.ZERO);
        bird.moveTo(target.x, target.y, target.z, owner.yBodyRot, 0);
        bird.setNoGravity(true);
    }

    private boolean restoreAtOwner(ReconBirdEntity bird, ServerPlayer owner) {
        Vec3 target = shoulderPosition(owner, rightShoulder);
        if (bird.position().distanceToSqr(target) > ATTACH_DISTANCE_SQUARED
                || !isAttachmentPathClear(bird, target)) return false;
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        flight.restoreAttachment();
        pendingRestore = false;
        perched = true;
        bird.setNoGravity(true);
        bird.setDeltaMovement(Vec3.ZERO);
        return true;
    }

    /** 正常登出保留肩靠意图；跨维度或死亡由调用方明确取消。 */
    public void suspendForLogout(ReconBirdEntity bird) {
        if (!perched) return;
        perched = false;
        pendingRestore = true;
        restoreTicks = 100;
        bird.setNoGravity(true);
        bird.setDeltaMovement(Vec3.ZERO);
    }

    public boolean awaitingOwner() { return pendingRestore; }

    /** 从物品重新部署时释放世界中的暂存肩部约束。 */
    public void clearStoredAttachment() {
        pendingRestore = false;
        perched = false;
    }

    private static boolean canPerch(ReconBirdEntity bird, ServerPlayer owner) {
        return owner != null && bird.level() == owner.level() && OwnerIdentity.matches(bird.getOwnerId(), owner.getUUID())
                && owner.isAlive() && !owner.isRemoved() && !owner.isSpectator() && !owner.isSwimming()
                && !owner.isFallFlying() && !owner.getAbilities().flying;
    }

    /** 临近主人时，如果首选肩膀被挡住，尝试另一侧。 */
    public Vec3 approachPosition(ReconBirdEntity bird, ServerPlayer owner) {
        Vec3 preferred = shoulderPosition(owner, rightShoulder);
        if (bird.position().distanceToSqr(preferred) <= TRACK_DISTANCE_SQUARED
                && !isAttachmentPathClear(bird, preferred)) {
            Vec3 alternate = shoulderPosition(owner, !rightShoulder);
            if (isAttachmentPathClear(bird, alternate)) return alternate;
        }
        return preferred;
    }

    /** 以主人身体朝向和当前姿势眼高计算附着坐标。 */
    public Vec3 shoulderPosition(ServerPlayer owner) {
        return shoulderPosition(owner, rightShoulder);
    }

    private static Vec3 shoulderPosition(ServerPlayer owner, boolean right) {
        double yaw = Math.toRadians(owner.yBodyRot);
        double lateral = right ? 0.42 : -0.42;
        return new Vec3(owner.getX() + Math.cos(yaw) * lateral, owner.getEyeY() - 0.36,
                owner.getZ() + Math.sin(yaw) * lateral);
    }

    /** 检查从当前位置至肩部所扫过的包围盒是否有方块阻挡。 */
    public boolean isAttachmentPathClear(ReconBirdEntity bird, Vec3 target) {
        Vec3 delta = target.subtract(bird.position());
        var area = bird.getBoundingBox().expandTowards(delta);
        BlockPos min = BlockPos.containing(area.minX, area.minY, area.minZ);
        BlockPos max = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return bird.level().hasChunksAt(min, max) && bird.level().noBlockCollision(bird, area);
    }

    @Override public void save(CompoundTag tag) {
        // 保存实体现状；全程只有区块实体一个来源。
        tag.putBoolean("WasPerched", perched || pendingRestore);
        tag.putBoolean("RightShoulder", rightShoulder);
    }
    @Override public void load(CompoundTag tag) {
        perched = false;
        pendingRestore = tag.getBoolean("WasPerched");
        restoreTicks = 100;
        rightShoulder = tag.getBoolean("RightShoulder");
    }
}
