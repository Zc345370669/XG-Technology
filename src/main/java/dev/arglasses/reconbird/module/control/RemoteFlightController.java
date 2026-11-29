package dev.arglasses.reconbird.module.control;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import dev.arglasses.reconbird.network.RemoteControlPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 临时遥控会话，不写入 NBT；输入断流自动失效，避免离线后继续飞行。 */
public final class RemoteFlightController {
    private record Input(java.lang.ref.WeakReference<ServerPlayer> owner, ResourceKey<Level> dimension, long lastTick,
                         byte forward, byte turn, byte vertical, float yaw, float pitch) {}
    private Input input;

    public RemoteFlightController() {}
    public static void accept(ServerPlayer player, ReconBirdEntity bird, RemoteControlPayload msg) {
        if (!BirdCommandService.authorized(player, bird)) return;
        if (!msg.active()) {
            stop(bird);
            return;
        }
        if (!msg.validInput()) return;
        if (!active(bird) && !BirdCommandService.stop(player, bird)) return;
        ShoulderPerchModule perch = bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class);
        if (perch.isPerched()) perch.detach(bird);
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (flight.state() == FlightState.GROUNDED || flight.state() == FlightState.LANDING)
            flight.requestState(FlightState.TAKING_OFF);
        else if (flight.state() == FlightState.HOVERING || flight.state() == FlightState.GLIDING)
            flight.requestState(FlightState.FLYING);
        BirdCommandService.cancelOrbit(bird);
        bird.remoteController().input = new Input(new java.lang.ref.WeakReference<>(player), bird.level().dimension(), bird.level().getGameTime(), msg.forward(), msg.turn(), msg.vertical(), msg.yaw(), msg.pitch());
    }
    public static void stop(ReconBirdEntity bird) {
        if (bird.remoteController().input == null) return;
        bird.remoteController().input = null;
        bird.setDeltaMovement(Vec3.ZERO);
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (flight.state() == FlightState.FLYING || flight.state() == FlightState.GLIDING
                || flight.state() == FlightState.TAKING_OFF) flight.requestState(FlightState.HOVERING);
    }

    public static boolean active(ReconBirdEntity bird) {
        Input input = bird.remoteController().input;
        if (input == null) return false;
        long elapsed = bird.level().getGameTime() - input.lastTick();
        if (elapsed < 0 || elapsed > 8 || !input.dimension().equals(bird.level().dimension())
                || !BirdCommandService.authorized(input.owner().get(), bird)) {
            stop(bird);
            return false;
        }
        return true;
    }
    /** 在原飞行模块更新速度后叠加遥控速度；仍由原版碰撞系统负责位移。 */
    public static void apply(ReconBirdEntity bird) {
        if (!active(bird)) return;
        Input input = bird.remoteController().input;
        FlightState state = bird.getBirdModules().require("flight", FlightModule.class).state();
        if (state == FlightState.PERCHED || state == FlightState.LANDING || state == FlightState.GROUNDED) return;
        float yaw = bird.getYRot();
        float diff = net.minecraft.util.Mth.wrapDegrees(input.yaw() - yaw);
        yaw += net.minecraft.util.Mth.clamp(diff, -5.0f, 5.0f) + input.turn() * 1.5f;
        bird.setYRot(yaw);
        bird.setYHeadRot(yaw);
        float pitch = bird.getXRot();
        pitch += net.minecraft.util.Mth.clamp(input.pitch() - pitch, -4.0f, 4.0f);
        bird.setXRot(pitch);
        float radians = (float)Math.toRadians(yaw);
        double speed = input.forward() >= 0 ? 0.36 : 0.16;
        double dx = -Math.sin(radians) * speed * input.forward();
        double dz = Math.cos(radians) * speed * input.forward();
        Vec3 old = bird.getDeltaMovement();
        double x = old.x * 0.72 + dx * 0.28;
        double z = old.z * 0.72 + dz * 0.28;
        double y = input.vertical() != 0 ? input.vertical() * 0.18 : old.y * 0.68;
        // 前飞时鼠标俯仰提供轻微升降趋势；主动空格/Shift 优先。
        if (input.vertical() == 0 && input.forward() > 0) {
            y += -Math.sin(Math.toRadians(pitch)) * 0.065;
        }
        if (input.vertical() == 0 && input.forward() != 0) {
            // 波浪式真实高度变化：约 44 tick 一周期；主动升降优先。
            y += Math.sin(bird.tickCount * (Math.PI * 2 / 44.0)) * 0.018;
        }
        if (state == FlightState.TAKING_OFF) y = Math.max(0.15, y);
        // 保留原运动控制器的地形避障抬升，不用遥控指令强行覆盖。
        if (old.y > 0.08 && input.vertical() <= 0) y = Math.max(y, old.y);
        if (!NavigationModule.isFlightChunkAvailable(bird,
                BlockPos.containing(bird.getX() + x * 4, bird.getY(), bird.getZ() + z * 4))) {
            x = 0;
            z = 0;
        }
        bird.setDeltaMovement(x, net.minecraft.util.Mth.clamp(y, -0.15, 0.23), z);
        bird.hasImpulse = true;
    }
}
