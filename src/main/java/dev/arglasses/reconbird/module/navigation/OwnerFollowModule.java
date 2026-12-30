/*
 * AR Recon Bird | 统一模块化架构 | v0.11.4
 * 【职责】跟随主人的服务端目标生成器；不直接修改实体位置和速度。
 * 【依赖】主人身份 OwnershipModule、导航 NavigationModule、飞行 FlightModule。
 * 【修改指南】跟随距离、刷新周期和失联处理集中在此类；禁止使用传送追赶。
 */
package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** 主人跟随：只向导航模块提供真实世界坐标，移动由飞行模块执行。 */
public final class OwnerFollowModule implements BirdModule {
    private static final double FOLLOW_START = 8.0;
    private static final double FOLLOW_STOP = 4.0;
    private static final double HEIGHT_OFFSET = 8.0; // 主人上方的常规巡航高度
    private static final double MAX_FOLLOW_DISTANCE = 192.0;
    private static final int UPDATE_INTERVAL = 5;
    // 停止半径针对巡航目标，而主人安全距离与维度验证仍使用实际实体。
    private static final double GOAL_UPDATE_DISTANCE_SQ = 1.0;
    private boolean enabled;
    private int updateCooldown;
    private boolean ownsNavigationTarget;
    private Vec3 smoothedTarget;

    @Override public String id() { return "owner_follow"; }
    public boolean enabled() { return enabled; }


    /** 指令层须先核实操作者为主人；禁用时只清理本模块创建的导航目标。 */
    public boolean setEnabled(ReconBirdEntity bird, boolean value) {
        if (bird.level().isClientSide()) return false;
        if (value) {
            bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).cancel(bird);
            PatrolReturnModule tasks = bird.getBirdModules().require("patrol_return", PatrolReturnModule.class);
            if (tasks.mode() != PatrolReturnModule.Mode.IDLE) tasks.stop(bird);
            else bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        }
        enabled = value;
        smoothedTarget = null;
        updateCooldown = 0;
        if (!value) clearOwnedTarget(bird);
        return true;
    }

    private void clearOwnedTarget(ReconBirdEntity bird) {
        if (ownsNavigationTarget) {
            bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
            ownsNavigationTarget = false;
        }
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (!enabled) return;
        PatrolReturnModule.Mode task = bird.getBirdModules()
                .require("patrol_return", PatrolReturnModule.class).mode();
        if (task == PatrolReturnModule.Mode.PATROL || task == PatrolReturnModule.Mode.RETURNING) {
            enabled = false;
            ownsNavigationTarget = false;
            smoothedTarget = null;
            return;
        }
        ServerPlayer owner = BirdCommandService.loadedOwner(bird);
        // 离线、跨维度或距离过远时停止更新，不传送、不跨维度追踪。
        if (!BirdCommandService.availableOwner(owner, bird)) {
            clearOwnedTarget(bird);
            smoothedTarget = null;
            updateCooldown = 0;
            return;
        }
        if (--updateCooldown > 0) return;
        updateCooldown = UPDATE_INTERVAL;
        Vec3 desired = owner.position().add(0, HEIGHT_OFFSET, 0);
        if (bird.distanceToSqr(owner) > MAX_FOLLOW_DISTANCE * MAX_FOLLOW_DISTANCE) {
            clearOwnedTarget(bird);
            smoothedTarget = null;
            return;
        }
        smoothedTarget = smoothedTarget == null || smoothedTarget.distanceToSqr(desired) > 32 * 32
                ? desired : smoothedTarget.lerp(desired, .53);
        var nav = bird.getBirdModules().require("navigation", NavigationModule.class);
        double goalDistanceSq = bird.position().distanceToSqr(desired);
        if (goalDistanceSq <= FOLLOW_STOP * FOLLOW_STOP) {
            clearOwnedTarget(bird);
            return;
        }
        if (!ownsNavigationTarget && goalDistanceSq < FOLLOW_START * FOLLOW_START) return;
        if (ownsNavigationTarget && nav.target() != null
                && nav.target().distanceToSqr(smoothedTarget) < GOAL_UPDATE_DISTANCE_SQ) return;
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (flight.flyTo(bird, smoothedTarget)) {
            ownsNavigationTarget = true;
            nav.markTransientTarget();
        }
    }

    @Override public void save(CompoundTag tag) { tag.putBoolean("Enabled", enabled); }
    @Override public void load(CompoundTag tag) {
        enabled = tag.getBoolean("Enabled");
        smoothedTarget = null;
        updateCooldown = 0;
        ownsNavigationTarget = false; // 加载后必须重新计算目标，不接管其他模块的目标。
    }
}
