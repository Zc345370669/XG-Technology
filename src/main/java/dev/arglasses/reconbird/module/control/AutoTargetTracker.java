package dev.arglasses.reconbird.module.control;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 目标跟踪保存最后已知位置和剩余搜索容限，重启后重新核实实体与权限。 */
public final class AutoTargetTracker {
    private static final double TARGET_RANGE_SQR = 64 * 64;
    private static final int LOST_LIMIT = 60;
    private record Session(UUID target, Vec3 lastSeen, int lostTicks, ResourceLocation dimension, boolean visible) {}
    private Session session;

    public AutoTargetTracker() {}

    public static void request(ServerPlayer owner, ReconBirdEntity bird, UUID targetId, boolean enabled) {
        if (!BirdCommandService.controlAuthorized(owner, bird)) return;
        if (!enabled) { stop(bird); return; }
        if (RemoteFlightController.active(bird)) return; // 手动控制优先
        LivingEntity target = find(bird, targetId);
        if (target == null || !visible(bird, target) || !BirdCommandService.stop(owner, bird)) return;
        BirdCommandService.autonomy(bird).clearHold();
        bird.targetTracker().session = new Session(targetId, target.position(), 0, bird.level().dimension().location(), true);
    }

    public static void stop(ReconBirdEntity bird) {
        if (bird.targetTracker().session == null) return;
        bird.targetTracker().session = null;
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
    }

    public boolean active() { return session != null; }
    /** 融合层只共享仍可见的服务端跟随目标，遮挡后不再发布其位置。 */
    public UUID visibleTarget() { return targetVisible() ? session.target() : null; }

    public boolean targetVisible() { return session != null && session.visible(); }

    public static void tick(ReconBirdEntity bird) {
        Session s = bird.targetTracker().session;
        if (s == null) return;
        if (!s.dimension().equals(bird.level().dimension().location())) { stop(bird); return; }
        var owner = BirdCommandService.loadedOwner(bird);
        boolean manual = RemoteFlightController.active(bird);
        if (manual || !BirdCommandService.authorized(owner, bird)) {
            if (s.visible()) bird.targetTracker().session = new Session(s.target(), s.lastSeen(), s.lostTicks(), s.dimension(), false);
            if (!manual) bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
            return;
        }
        LivingEntity target = find(bird, s.target);
        boolean seen = target != null && visible(bird, target);
        int lost = seen ? 0 : s.lostTicks + 1;
        if (lost > LOST_LIMIT) { stop(bird); return; }
        Vec3 last = seen ? target.position() : s.lastSeen;
        bird.targetTracker().session = new Session(s.target, last, lost, s.dimension, seen);
        // 跟踪时保留水平 9 格安全距离；遮挡时只搜索最后已知位置，不穿墙追踪。
        Vec3 desired;
        if (seen) {
            Vec3 away = bird.position().subtract(last);
            Vec3 flat = new Vec3(away.x, 0, away.z);
            if (flat.lengthSqr() < 0.01) flat = new Vec3(1, 0, 0);
            desired = last.add(flat.normalize().scale(9.0)).add(0, 7.0, 0);
        } else desired = last.add(0, 9.0, 0);
        if (desired.y < bird.level().getMinBuildHeight() + 3 || desired.y >= bird.level().getMaxBuildHeight() - 3) {
            stop(bird); return;
        }
        NavigationModule nav = bird.getBirdModules().require("navigation", NavigationModule.class);
        if (!NavigationModule.isFlightChunkAvailable(bird, BlockPos.containing(desired))
                || bird.position().distanceToSqr(desired) <= 2.5 * 2.5) {
            nav.clearTarget();
            return;
        }
        if (bird.getBirdModules().require("flight", FlightModule.class).flyTo(bird, desired)) {
            nav.markTransientTarget();
        } else {
            stop(bird);
        }
    }

    /** 只保存可重新验证的数据，旧版本和未保存目标的实体自然保持空闲。 */
    public CompoundTag save() {
        var tag = new CompoundTag();
        if (session == null) return tag;
        tag.putUUID("Target", session.target());
        tag.putString("Dimension", session.dimension().toString());
        tag.putDouble("X", session.lastSeen().x);
        tag.putDouble("Y", session.lastSeen().y);
        tag.putDouble("Z", session.lastSeen().z);
        tag.putInt("Lost", session.lostTicks());
        return tag;
    }

    public void load(CompoundTag tag) {
        session = null;
        if (!tag.hasUUID("Target") || !tag.contains("X", Tag.TAG_ANY_NUMERIC)
                || !tag.contains("Y", Tag.TAG_ANY_NUMERIC) || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) return;
        var dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        var last = new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
        if (dimension == null || !Double.isFinite(last.lengthSqr()) || Math.abs(last.x) > 30_000_000
                || Math.abs(last.z) > 30_000_000 || Math.abs(last.y) > 4096) return;
        session = new Session(tag.getUUID("Target"), last, Math.clamp(tag.getInt("Lost"), 0, LOST_LIMIT), dimension, false);
    }

    private static LivingEntity find(ReconBirdEntity bird, UUID id) {
        if (id == null || !(bird.level() instanceof ServerLevel level)) return null;
        return level.getEntity(id) instanceof LivingEntity target ? target : null;
    }
    private static boolean visible(ReconBirdEntity bird, LivingEntity target) {
        return target != bird && target.isAlive() && !target.isSpectator()
                && !dev.arglasses.compat.entity.EntityRelations.friendly(target,
                        dev.arglasses.reconbird.module.navigation.BirdCommandService.loadedOwner(bird),bird.getOwnerId())
                && !target.getUUID().equals(bird.getOwnerId())
                && bird.distanceToSqr(target) <= TARGET_RANGE_SQR
                && NavigationModule.simulatedPath(bird, bird.getEyePosition(), target.getEyePosition())
                && bird.hasLineOfSight(target);
    }
}
