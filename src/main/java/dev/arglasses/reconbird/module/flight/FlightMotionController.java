package dev.arglasses.reconbird.module.flight;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.world.phys.Vec3;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.navigation.OwnerRecallModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 机械鸟服务端飞行运动控制器。
 * 仅负责无目标点的基础垂直飞行和速度阻尼；导航、避障与玩家指令不属于本类。
 * 所有数值以方块/Tick 为单位，使用实体原有碰撞移动，不使用传送。
 * 修改参数时须同时检查多人同步、碰撞及降落安全性。
 */
public final class FlightMotionController {
    private static final double TAKEOFF_UP = 0.16;
    private static final double MAX_RISE = 0.23;
    private static final double MAX_DESCENT = -0.15;
    private static final double HOVER_DAMPING = 0.55;
    private static final double AIR_DAMPING = 0.94;
    private static final double GLIDE_GRAVITY = -0.018;
    private static final double LANDING_GRAVITY = -0.045;
    private static final double MAX_HORIZONTAL = 0.38;
    private static final double MIN_TERRAIN_CLEARANCE = 5.0;
    private static final double WAVE_AMPLITUDE = 0.022; // 每 tick 垂直速度的小幅修正
    private static final double WAVE_PERIOD_TICKS = 44.0;
    private int terrainCooldown;
    private double cachedGroundY = Double.NaN;


    /** 服务端调用：控制速度，不直接移动位置；交给 Minecraft 实体碰撞系统执行。 */
    public void update(ReconBirdEntity bird, FlightState state) {
        if (state == FlightState.PERCHED) return;
        if (state == FlightState.GROUNDED) {
            bird.setNoGravity(false);
            return;
        }
        var owner=dev.arglasses.reconbird.module.navigation.BirdCommandService.loadedOwner(bird);
        double drive=1+Math.min(.30,dev.arglasses.core.smart.PlayerTech.bonus(owner,dev.arglasses.core.smart.PlayerTech.Module.POWER));
        double lateral=MAX_HORIZONTAL*drive;
        Vec3 current = bird.getDeltaMovement();
        double x = clamp(current.x * AIR_DAMPING, -lateral, lateral);
        double z = clamp(current.z * AIR_DAMPING, -lateral, lateral);
        // 遥控时不叠加自主巡航的离地补偿。实体碰撞和遥控前向净空检查仍然执行。
        if((state==FlightState.FLYING||state==FlightState.HOVERING||state==FlightState.GLIDING)
                &&dev.arglasses.reconbird.module.control.RemoteFlightController.active(bird)){
            bird.setNoGravity(true);
            terrainCooldown=0;
            return;
        }
        double y;
        switch (state) {
            case TAKING_OFF -> {
                y = clamp(Math.max(current.y, TAKEOFF_UP), 0.0, MAX_RISE);
                // 起飞后通过状态机确认进入空中状态。
            }
            case HOVERING -> {
                x *= HOVER_DAMPING;
                z *= HOVER_DAMPING;
                y = clamp(-current.y * 0.15, -0.035, 0.035);
            }
            case GLIDING -> y = clamp(current.y + GLIDE_GRAVITY, MAX_DESCENT, MAX_RISE);
            case LANDING -> y = clamp(current.y + LANDING_GRAVITY, MAX_DESCENT, 0.0);
            case FLYING -> y = clamp(current.y * 0.75, -0.045, 0.075);
            default -> { return; }
        }
        // 导航仅提供目标，运动控制器负责朝目标平滑转向；不绕过碰撞系统。
        boolean finalApproach = false;
        boolean patrolCorridor = false;
        boolean constrainedOrbit = false;
        if (state == FlightState.FLYING) {
            NavigationModule navigation = bird.getBirdModules().require("navigation", NavigationModule.class);
            Vec3 target = bird.waitingForOwner()
                    || dev.arglasses.reconbird.module.control.RemoteFlightController.active(bird)
                    ? null : navigation.steeringTarget();
            if (target != null) {
                Vec3 delta = target.subtract(bird.position());
                finalApproach = target == navigation.target() && delta.lengthSqr() <= 8 * 8
                        && isClearFinalApproach(bird, target);
                var mode = bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).mode();
                patrolCorridor = mode == PatrolReturnModule.Mode.PATROL
                        || mode == PatrolReturnModule.Mode.RETURNING;
                var orbit=bird.getBirdModules().require("orbit", dev.arglasses.reconbird.module.navigation.OrbitModule.class);
                boolean orbiting=orbit.mode()!=dev.arglasses.reconbird.module.navigation.OrbitModule.Mode.OFF;
                constrainedOrbit=orbiting && orbit.speedFactor()<.99 && !navigation.isStalled();
                double horizontal = delta.horizontalDistance();
                if (patrolCorridor) {
                    // Keep horizontal and vertical velocity on the sampled 3D leg.
                    // Clamp a common scale so a climb cannot hit the wall before gaining altitude.
                    double verticalLimit = delta.y < 0 ? -MAX_DESCENT : MAX_RISE;
                    double scale = Math.min(0.2, Math.min(lateral / Math.max(0.001, horizontal),
                            verticalLimit / Math.max(0.001, Math.abs(delta.y))));
                    x = current.x * 0.78 + delta.x * scale * 0.22;
                    y = current.y * 0.78 + delta.y * scale * 0.22;
                    z = current.z * 0.78 + delta.z * scale * 0.22;
                } else {
                    if (horizontal > 0.25) {
                        double speed = finalApproach ? Math.min(horizontal * 0.15, lateral)
                                : orbiting ? dev.arglasses.core.config.ReconFlightConfig.SPEED.get()*orbit.speedFactor()*drive : lateral;
                        x = clamp(x * 0.80 + delta.x / horizontal * speed * 0.20, -lateral, lateral);
                        z = clamp(z * 0.80 + delta.z / horizontal * speed * 0.20, -lateral, lateral);
                    } else {
                        x *= HOVER_DAMPING;
                        z *= HOVER_DAMPING;
                    }
                    y = clamp(y * 0.75 + clamp(delta.y * 0.06, -0.12, 0.12) * 0.25, -0.12, MAX_RISE);
                    if (!finalApproach && horizontal > 3.0 && Math.abs(delta.y) < 3.0 && !navigation.isStalled()) {
                        double phase = bird.tickCount * (Math.PI * 2.0 / WAVE_PERIOD_TICKS);
                        y += Math.sin(phase) * WAVE_AMPLITUDE;
                    }
                }
                if (horizontal > .25 && x*x+z*z > .0009) {
                    float targetYaw=(float)Math.toDegrees(Math.atan2(-x,z));
                    bird.setYRot(Mth.approachDegrees(bird.getYRot(),targetYaw,10f));
                }
            }
        }
        // 地形高度缓存：避免每 tick 查询；只对已加载区块采样，不触发区块加载。
        if (finalApproach || patrolCorridor || constrainedOrbit) {
            // The validated corridor or docking approach can end below cruising clearance.
            terrainCooldown = 0;
        } else if (state == FlightState.FLYING || state == FlightState.GLIDING) {
            BlockPos ahead = BlockPos.containing(bird.getX() + x * 12.0, bird.getY(), bird.getZ() + z * 12.0);
            if (--terrainCooldown <= 0) {
                terrainCooldown = 10;
                cachedGroundY = bird.level().hasChunkAt(ahead)
                        ? bird.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ahead.getX(), ahead.getZ())
                        : Double.NaN;
            }
            if (Double.isFinite(cachedGroundY)) {
                double clearance = bird.getY() - cachedGroundY;
                if (clearance < MIN_TERRAIN_CLEARANCE + 2.0) {
                    double correction = Math.min(MAX_RISE, Math.max(0.06,
                            (MIN_TERRAIN_CLEARANCE + 2.0 - clearance) * 0.045));
                    y = Math.max(y, correction); // 避障优先于波浪下降段
                }
            }
        }
        bird.setNoGravity(true);
        bird.setDeltaMovement(x, clamp(y, MAX_DESCENT, MAX_RISE), z);
        bird.hasImpulse = true;
    }

    private static boolean isClearFinalApproach(ReconBirdEntity bird, Vec3 target) {
        var modules = bird.getBirdModules();
        var patrol = modules.require("patrol_return", PatrolReturnModule.class);
        boolean landingTask = modules.require("owner_recall", OwnerRecallModule.class).active()
                || (patrol.mode() == PatrolReturnModule.Mode.RETURNING && target.equals(patrol.home()));
        return landingTask && modules.require("shoulder_perch", ShoulderPerchModule.class)
                .isAttachmentPathClear(bird, target);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
