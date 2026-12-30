/* AR Recon Bird | 服务端统一指令入口
 * 所有调用必须在服务器主线程执行；网络处理程序也使用此入口。
 * 只允许实体主人控制，不允许客户端直接更改任务模块。
 */
package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.control.AutoTargetTracker;
import dev.arglasses.reconbird.module.control.RemoteFlightController;
import dev.arglasses.reconbird.module.core.OwnerIdentity;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** 集中权限校验，便于后续命令、物品交互和网络包复用。 */
public final class BirdCommandService {
    private BirdCommandService() {}
    public static boolean authorized(ServerPlayer player, ReconBirdEntity bird) {
        return bird != null && bird.isAlive() && !bird.isRemoved()
                && availableOwner(player, bird)
                && player.distanceToSqr(bird) <= dev.arglasses.core.smart.PlayerTech.communicationsSquared(player);
    }

    /** 遥控租约与新的人为指令要求佩戴；飞行中的安全任务使用原本的所有权校验。 */
    public static boolean controlAuthorized(ServerPlayer player, ReconBirdEntity bird) {
        return authorized(player,bird) && dev.arglasses.equipment.Equipment.canEquip(dev.arglasses.equipment.Equipment.worn(player));
    }

    public static boolean availableOwner(ServerPlayer player, ReconBirdEntity bird) {
        return online(player) && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && player.level() == bird.level()
                && OwnerIdentity.matches(bird.getOwnerId(), player.getUUID());
    }
    public static ServerPlayer loadedOwner(ReconBirdEntity bird) {
        var id = bird.getOwnerId();
        var server = bird.getServer();
        return id == null || server == null ? null : server.getPlayerList().getPlayer(id);
    }

    public static boolean online(ServerPlayer player) {
        return player != null && player.getServer() != null
                && player.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && !player.hasDisconnected();
    }
    public static boolean follow(ServerPlayer player, ReconBirdEntity bird, boolean enabled) {
        if (!authorized(player, bird)) return false;
        if (enabled) { stopTransientControl(bird); cancelOrbit(bird); autonomy(bird).clearHold(); }
        else autonomy(bird).returned();
        return bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, enabled);
    }
    public static boolean flyTo(ServerPlayer player, ReconBirdEntity bird, Vec3 destination) {
        if (!authorized(player, bird) || !NavigationModule.canTarget(bird, destination)) return false;
        stopTransientControl(bird);
        cancelOrbit(bird);
        bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).cancel(bird);
        bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).stop(bird);
        bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, false);
        autonomy(bird).clearHold();
        return bird.getBirdModules().require("flight", FlightModule.class).flyTo(bird, destination);
    }
    /** 地图任务在服务端验证局部绕行结果，失败时保留现有任务。 */
    public static boolean navigateMap(ServerPlayer player, ReconBirdEntity bird, Vec3 destination) {
        if (!authorized(player,bird) || !NavigationModule.canTarget(bird,destination)
                || !(destination.distanceToSqr(player.position())<=96*96)) return false;
        var result=PatrolDetourPlanner.plan(bird,bird.position(),destination);
        return (result.status()==PatrolDetourPlanner.Status.CLEAR || result.status()==PatrolDetourPlanner.Status.DETOUR)
                && flyTo(player,bird,destination);
    }

    public static boolean patrol(ServerPlayer player, ReconBirdEntity bird, List<Vec3> points) {
        return patrol(player, bird, points, true);
    }

    public static boolean patrol(ServerPlayer player, ReconBirdEntity bird, List<Vec3> points, boolean repeat) {
        if (!authorized(player, bird) || points == null || points.isEmpty() || points.size() > 16) return false;
        // Validate even for internal callers, not only for network packets.
        for (Vec3 point : points) {
            if (!PatrolReturnModule.valid(bird, point)) return false;
        }
        // A new patrol supersedes stale remote inputs and target-follow state.
        stopTransientControl(bird);
        cancelOrbit(bird);
        bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).cancel(bird);
        bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, false);
        autonomy(bird).clearHold();
        return bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).startPatrol(bird, points, repeat);
    }
    public static boolean returnHome(ServerPlayer player, ReconBirdEntity bird) {
        if (!authorized(player, bird)) return false;
        cancelOrbit(bird);
        return bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).returnHome(bird);
    }
    public static boolean setHome(ServerPlayer player, ReconBirdEntity bird) {
        return authorized(player, bird) && bird.getBirdModules()
                .require("patrol_return", PatrolReturnModule.class).setHome(bird);
    }
    /** 主人召回到附近，不代表完成肩膀附着。 */
    public static boolean recall(ServerPlayer player, ReconBirdEntity bird) {
        if (!authorized(player, bird)) return false;
        stopTransientControl(bird);
        cancelOrbit(bird);
        return bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).start(bird);
    }
    public static boolean orbit(ServerPlayer player, ReconBirdEntity bird, boolean fixed) {
        if (!stop(player, bird)) return false;
        autonomy(bird).clearHold();
        bird.getBirdModules().require("orbit", OrbitModule.class)
                .start(bird, fixed ? OrbitModule.Mode.FIXED : OrbitModule.Mode.PLAYER,
                        fixed ? bird.position().subtract(0, dev.arglasses.core.config.ReconFlightConfig.HEIGHT.get(), 0) : player.position());
        return true;
    }
    public static AutonomyModule autonomy(ReconBirdEntity bird) {
        return bird.getBirdModules().require("autonomy", AutonomyModule.class);
    }

    public static void cancelOrbit(ReconBirdEntity bird) {
        bird.getBirdModules().require("orbit", OrbitModule.class).stop(bird);
    }

    static void stopTransientControl(ReconBirdEntity bird) {
        RemoteFlightController.stop(bird);
        AutoTargetTracker.stop(bird);
    }

    public static boolean hover(ServerPlayer player, ReconBirdEntity bird) {
        if (!stop(player, bird)) return false;
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        switch (flight.state()) {
            case TAKING_OFF, FLYING, GLIDING -> flight.requestState(FlightState.HOVERING);
            default -> { }
        }
        return true;
    }

    public static boolean stop(ServerPlayer player, ReconBirdEntity bird) {
        if (!authorized(player, bird)) return false;
        stopTransientControl(bird);
        cancelOrbit(bird);
        bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).cancel(bird);
        bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, false);
        autonomy(bird).returned();
        return bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).stop(bird);
    }
}
