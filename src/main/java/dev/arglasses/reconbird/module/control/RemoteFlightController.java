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
import dev.arglasses.reconbird.module.power.EnergyModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import net.minecraft.network.chat.Component;

/** 临时遥控会话，不写入 NBT；输入断流自动失效，避免离线后继续飞行。 */
public final class RemoteFlightController {
    private record Input(java.lang.ref.WeakReference<ServerPlayer> owner, ResourceKey<Level> dimension, long lastTick,
                         byte forward, byte turn, byte vertical, float yaw, float pitch, boolean boost, boolean brake) {}
    private Input input;

    public RemoteFlightController() {}
    public static void accept(ServerPlayer player, ReconBirdEntity bird, RemoteControlPayload msg) {
        if (!BirdCommandService.controlAuthorized(player, bird)) return;
        if (!msg.active()) {
            boolean released = stop(bird);
            if (released && BirdCommandService.availableOwner(player, bird))
                player.displayClientMessage(Component.translatable("camera.arglasses.autonomy_resumed"), true);
            return;
        }
        if (bird.hingeStamp()<0 || !msg.validInput() || player.isPassenger()
                || bird.getBirdModules().require("energy", EnergyModule.class).low()) return;
        if (!active(bird)) {
            // 遥控仅借用飞行控制权，任务、航点和导航目标仍留在原模块。
            resetSteering(bird);
            bird.setDeltaMovement(Vec3.ZERO);
        }
        ShoulderPerchModule perch = bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class);
        if (perch.isPerched()) perch.detach(bird);
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (flight.state() == FlightState.GROUNDED || flight.state() == FlightState.LANDING)
            flight.requestState(FlightState.TAKING_OFF);
        else if (flight.state() == FlightState.HOVERING || flight.state() == FlightState.GLIDING)
            flight.requestState(FlightState.FLYING);
        bird.remoteController().input = new Input(new java.lang.ref.WeakReference<>(player), bird.level().dimension(), bird.level().getGameTime(), msg.forward(), msg.turn(), msg.vertical(), msg.yaw(), msg.pitch(), msg.boost(), msg.brake());
    }
    public static boolean stop(ReconBirdEntity bird) {
        if (bird.remoteController().input == null) return false;
        bird.remoteController().input = null;
        bird.setDeltaMovement(Vec3.ZERO);
        resetSteering(bird);
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        var nav = bird.getBirdModules().require("navigation", NavigationModule.class);
        if (flight.state() == FlightState.FLYING || flight.state() == FlightState.GLIDING)
            flight.requestState(nav.hasTarget() ? FlightState.FLYING : FlightState.HOVERING);
        return true;
    }

    private static void resetSteering(ReconBirdEntity bird) {
        var modules = bird.getBirdModules();
        modules.require("navigation", NavigationModule.class).resetSteering();
        modules.require("patrol_return", PatrolReturnModule.class).restartPlanning();
    }

    public static boolean active(ReconBirdEntity bird) {
        Input input = bird.remoteController().input;
        if (input == null) return false;
        long elapsed = bird.level().getGameTime() - input.lastTick();
        if (bird.getBirdModules().require("energy",EnergyModule.class).low() || elapsed < 0 || elapsed > 8 || !input.dimension().equals(bird.level().dimension())
                || !BirdCommandService.controlAuthorized(input.owner().get(), bird)
                || input.owner().get().isPassenger()) {
            stop(bird);
            return false;
        }
        return true;
    }
    /** 在原飞行模块更新速度后叠加遥控速度；仍由原版碰撞系统负责位移。 */
    /**
     * 在模块更新后执行一次。服务端控制加速度、转向上限和扫掠碰撞，客户端不提交坐标。
     * 俯仰只作用于视轴，垂直速度单独衰减。起飞阶段保留离地保护。
     * @param bird 本次实体 tick 的机械鸟
     */
    public static void apply(ReconBirdEntity bird) {
        if (!active(bird)) return;
        Input input = bird.remoteController().input;
        FlightState state = bird.getBirdModules().require("flight", FlightModule.class).state();
        if (state == FlightState.PERCHED || state == FlightState.LANDING || state == FlightState.GROUNDED) return;
        float yaw = bird.getYRot();
        float diff = net.minecraft.util.Mth.wrapDegrees(input.yaw() - yaw);
        yaw += net.minecraft.util.Mth.clamp(diff, -18f, 18f);
        bird.setYBodyRot(yaw);
        bird.setYRot(yaw);
        bird.setYHeadRot(yaw);
        float pitch = bird.getXRot();
        pitch += net.minecraft.util.Mth.clamp(input.pitch() - pitch, -4.0f, 4.0f);
        bird.setXRot(pitch);
        float radians = (float)Math.toRadians(yaw);
        // MC 的零偏航沿 +Z，此时屏幕右侧是 -X。按二维长度归一化，避免斜飞提速。
        double speed=(input.boost()?.56:.34)/Math.max(1,Math.hypot(input.forward(),input.turn()));
        double dx=(-Math.sin(radians)*input.forward()-Math.cos(radians)*input.turn())*speed;
        double dz=( Math.cos(radians)*input.forward()-Math.sin(radians)*input.turn())*speed;
        Vec3 old=bird.getDeltaMovement();
        double gain=dx==0&&dz==0?.52:.36;
        double x=old.x+(dx-old.x)*gain;
        double z=old.z+(dz-old.z)*gain;
        double y=old.y*.42+input.vertical()*.58*(input.boost()?.23:.18);
        if (Math.abs(y)<.006)y=0;
        if (Math.hypot(x,z)<.006)x=z=0;
        if(input.brake())x=y=z=0;
        if(state==FlightState.TAKING_OFF)y=Math.max(.15,y);
        if (!NavigationModule.isFlightChunkAvailable(bird,
                BlockPos.containing(bird.getX() + x * 4, bird.getY(), bird.getZ() + z * 4))) {
            x = 0;
            z = 0;
        }
        y = net.minecraft.util.Mth.clamp(y, -0.15, 0.23);
        Vec3 movement = new Vec3(x, y, z);
        if (movement.lengthSqr() > .0001 && !clearSweep(bird, movement)) {
            Vec3 lift = new Vec3(0,y,0);
            movement = clearSweep(bird, lift) ? lift : Vec3.ZERO;
        }
        bird.setDeltaMovement(movement);
        bird.hasImpulse = true;
    }

    private static boolean clearSweep(ReconBirdEntity bird, Vec3 velocity) {
        var forward = velocity.scale(3);
        return NavigationModule.canApplyVelocity(bird, forward)
                && bird.level().noBlockCollision(bird, bird.getBoundingBox().expandTowards(forward));
    }
}
