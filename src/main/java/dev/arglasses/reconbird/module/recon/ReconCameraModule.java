package dev.arglasses.reconbird.module.recon;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import java.util.List;
import java.util.UUID;

/**
 * 机械眼侦察数据模块：仅服务端每 20 tick 扫描一次附近可见实体。
 * 不提供远程区块加载，不将实体列表直接同步给未授权玩家。
 * 该模块是后续客户端视角及 ARGlasses 适配的数据基础，不等于实时视频。
 */
public final class ReconCameraModule implements BirdModule {
    public static final double RANGE = 32.0;
    public static final int MAX_TARGETS = 16;
    private long lastScanTick = -1;
    private UUID nearestTarget, warned;
    private long nextWarning;
    private int visibleCount;
    private Vec3 lastKnownPosition = Vec3.ZERO;

    @Override public String id() { return "recon_camera"; }

    /** 实时相机原点（世界坐标）；不持有跨维度实体引用。 */
    public Vec3 cameraOrigin(ReconBirdEntity bird) {
        return bird.getEyePosition();
    }

    /** 相机朝向以实体当前姿态为准，单位为角度。 */
    public float cameraYaw(ReconBirdEntity bird) { return bird.getYRot(); }
    public float cameraPitch(ReconBirdEntity bird) { return bird.getXRot(); }
    public UUID nearestTarget() { return nearestTarget; }
    public int visibleCount() { return visibleCount; }
    public Vec3 lastKnownPosition() { return lastKnownPosition; }
    public long lastScanTick() { return lastScanTick; }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (bird.tickCount % 20 != 0) return;
        lastScanTick = bird.level().getGameTime();
        nearestTarget = null;
        visibleCount = 0;
        var owner = BirdCommandService.loadedOwner(bird);
        if (!bird.isAlive() || !BirdCommandService.availableOwner(owner, bird)) return;
        boolean identify = BirdCommandService.autonomy(bird).settings().identify()
                && BirdCommandService.controlAuthorized(owner, bird);
        LivingEntity threat = null;
        Vec3 origin = cameraOrigin(bird);
        AABB bounds = bird.getBoundingBox().inflate(RANGE);
        List<LivingEntity> candidates = bird.level().getEntitiesOfClass(LivingEntity.class, bounds,
                target -> target != bird && target.isAlive() && !target.isSpectator()
                        && !target.getUUID().equals(bird.getOwnerId())
                        && target.distanceToSqr(bird) <= RANGE * RANGE);
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : candidates) {
            double distance = candidate.distanceToSqr(origin);
            if (visibleCount >= MAX_TARGETS && distance >= nearestDistance) continue;
            if (!NavigationModule.simulatedPath(bird, origin, candidate.getEyePosition())
                    || !bird.hasLineOfSight(candidate)) continue;
            if (visibleCount < MAX_TARGETS) visibleCount++;
            if (identify && candidate instanceof net.minecraft.world.entity.monster.Enemy
                    && !dev.arglasses.compat.entity.EntityRelations.friendly(candidate, owner, bird.getOwnerId())
                    && (threat == null || candidate.distanceToSqr(bird) < threat.distanceToSqr(bird)))
                threat = candidate;
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearestTarget = candidate.getUUID();
                lastKnownPosition = candidate.position();
            }
        }
        if (threat == null) warned = null;
        else if (!threat.getUUID().equals(warned) && lastScanTick >= nextWarning) {
            warned = threat.getUUID();
            nextWarning = lastScanTick + 120;
            owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "camera.arglasses.autonomy_threat", threat.getDisplayName()), true);
        }
    }

    /** 只存储侦察结果快照；加载后不会立即认为旧目标仍然可见。 */
    @Override public void save(CompoundTag tag) {
        if (nearestTarget != null) tag.putUUID("LastTarget", nearestTarget);
        tag.putDouble("TargetX", lastKnownPosition.x);
        tag.putDouble("TargetY", lastKnownPosition.y);
        tag.putDouble("TargetZ", lastKnownPosition.z);
    }
    @Override public void load(CompoundTag tag) {
        nearestTarget = null;
        visibleCount = 0;
        lastScanTick = -1;
        double x = tag.getDouble("TargetX"), y = tag.getDouble("TargetY"), z = tag.getDouble("TargetZ");
        lastKnownPosition = Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                ? new Vec3(x, y, z) : Vec3.ZERO;
    }
}
