/*
 * AR Recon Bird | 自主导航任务模块 | v0.12.0
 * 【整体架构】实体 → 模块管理器 → 任务模块 → FlightModule → NavigationModule → 运动控制器。
 * 【职责】管理巡逻、返航、暂停和任务持久化；不直接移动实体。
 * 【修改指南】航点上限、停留时间、到达阈值集中定义；调用者负责主人权限校验。
 * 【限制】局部避障不保证封闭空间可达；不使用瞬移、跨维度追踪。
 */
package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/** 服务端自主任务调度：支持循环巡逻和返回起点；真实运动由飞行模块完成。 */
public final class PatrolReturnModule implements BirdModule {
    public enum Mode { IDLE, PATROL, RETURNING, PAUSED }
    private static final int MAX_POINTS = 16;
    private static final int MAX_OBSTACLE_FAILURES = 6;
    private static final double PLANNING_LEG = 64.0;
    private static final int REFRESH_TICKS = 10;
    private static final int WAIT_TICKS = 30;
    private static final double ARRIVAL_SQUARED = 2.25 * 2.25;
    private final List<Vec3> points = new ArrayList<>();
    private long routeRevision;
    private Mode mode = Mode.IDLE;
    private Vec3 home;
    private String homeDimension;
    /** 记录巡航路线创建时的维度，防止跨维度后沿旧坐标飞行。 */
    private String patrolDimension;
    private int index;
    private int cooldown;
    private int waiting;
    private boolean repeat = true;
    // Temporary server-side bypass; never persisted as a user waypoint.
    private Vec3 detour;
    private int detourFailures;
    // Cooldown after a blocked/unknown segment, avoiding repeated expensive scans.
    private int obstacleBackoff;
    // Track genuine movement toward a destination, not merely motion in circles.
    private final StuckRecoveryTracker progress = new StuckRecoveryTracker();
    private int recoveryAttempts;
    private static final int MAX_RECOVERY_ATTEMPTS = 4;
    private static final int RECOVERY_BACKOFF_TICKS = 20;

    @Override public String id() { return "patrol_return"; }
    public Mode mode() { return mode; }
    public List<Vec3> waypoints() { return List.copyOf(points); }
    public long routeRevision() { return routeRevision; }
    public Vec3 home() { return home; }

    private boolean waitingForOwner;
    public boolean waitingForOwner() { return waitingForOwner; }

    public int waypointIndex() { return mode == Mode.PATROL ? index : -1; }
    public int waypointCount() { return points.size(); }
    public Vec3 currentWaypoint() {
        if (mode == Mode.RETURNING) return home;
        return mode == Mode.PATROL && index >= 0 && index < points.size() ? points.get(index) : null;
    }
    public boolean recovering() { return (mode == Mode.PATROL || mode == Mode.RETURNING)
            && (detour != null || obstacleBackoff > 0 || recoveryAttempts != 0); }

    /** 暂停前后的参考位置可能不同，保留任务索引和等待进度，重新计算局部路线。 */
    public void restartPlanning() {
        detour = null;
        cooldown = 0;
        progress.reset();
    }

    /** 记录当前位置为返航点；应在部署成功后由可信服务端逻辑调用。 */
    public boolean setHome(ReconBirdEntity bird) {
        if (bird.level().isClientSide()) return false;
        home = bird.position();
        homeDimension = bird.level().dimension().location().toString();
        return true;
    }

    /** 原子替换巡逻航点：先验证全部数据，失败时不改变旧任务。 */
    public boolean startPatrol(ReconBirdEntity bird, List<Vec3> route) {
        return startPatrol(bird, route, true);
    }

    /** 一次性航线和循环巡逻共享同一组航点、持久化及避障逻辑。 */
    public boolean startPatrol(ReconBirdEntity bird, List<Vec3> route, boolean repeat) {
        if (bird.level().isClientSide() || route == null || route.isEmpty() || route.size() > MAX_POINTS) return false;
        for (Vec3 point : route) if (!valid(bird, point)) return false;
        cancelOwnerTasks(bird);
        points.clear();
        points.addAll(route);
        this.repeat = repeat;
        routeRevision++;
        patrolDimension = bird.level().dimension().location().toString();
        index = 0;
        waiting = 0;
        detour = null;
        detourFailures = 0;
        obstacleBackoff = 0;
        recoveryAttempts = 0;
        progress.reset();
        cooldown = 0;
        mode = Mode.PATROL;
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        return true;
    }

    /** 返回记录的真实世界坐标，不跨维度、不瞬移。 */
    public boolean returnHome(ReconBirdEntity bird) {
        if (bird.level().isClientSide() || !valid(bird, home) || !inHomeDimension(bird)) return false;
        cancelOwnerTasks(bird);
        mode = Mode.RETURNING;
        waiting = 0;
        detour = null;
        detourFailures = 0;
        obstacleBackoff = 0;
        recoveryAttempts = 0;
        progress.reset();
        cooldown = 0;
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        return true;
    }

    /** 暂停时取消本任务的目标，避免继续追逐旧航点。 */
    public boolean pause(ReconBirdEntity bird) {
        if (bird.level().isClientSide() || mode == Mode.IDLE) return false;
        mode = Mode.PAUSED;
        waitingForOwner = false;
        recoveryAttempts = 0;
        detourFailures = 0;
        waiting = 0;
        detour = null;
        bird.setDeltaMovement(Vec3.ZERO);
        obstacleBackoff = 0;
        progress.reset();
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        return true;
    }

    public boolean stop(ReconBirdEntity bird) {
        if (bird.level().isClientSide()) return false;
        mode = Mode.IDLE;
        waitingForOwner = false;
        index = 0;
        if (!points.isEmpty()) {
            points.clear();
            routeRevision++;
        }
        waiting = 0;
        detour = null;
        detourFailures = 0;
        obstacleBackoff = 0;
        recoveryAttempts = 0;
        progress.reset();
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        return true;
    }

    private void cancelOwnerTasks(ReconBirdEntity bird) {
        BirdCommandService.stopTransientControl(bird);
        bird.setDeltaMovement(Vec3.ZERO);
        bird.getBirdModules().require("owner_recall", OwnerRecallModule.class).cancel(bird);
        bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, false);
    }

    public boolean validateDimension(ReconBirdEntity bird) {
        boolean wrongDimension = (mode == Mode.RETURNING && !inHomeDimension(bird))
                || (mode == Mode.PATROL && !bird.level().dimension().location().toString().equals(patrolDimension));
        if (wrongDimension) pause(bird);
        return !wrongDimension;
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (mode != Mode.PATROL && mode != Mode.RETURNING) {
            waitingForOwner = false;
            return;
        }
        if (!validateDimension(bird)) return;
        var owner = BirdCommandService.loadedOwner(bird);
        if (!BirdCommandService.availableOwner(owner, bird)) {
            if (!waitingForOwner) {
                bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
                bird.setDeltaMovement(Vec3.ZERO);
                detour = null;
                progress.reset();
            }
            waitingForOwner = true;
            return;
        }
        if (waitingForOwner) {
            waitingForOwner = false;
            cooldown = 0;
        }
        if (cooldown-- > 0) return;
        cooldown = REFRESH_TICKS;
        if (obstacleBackoff > 0) {
            obstacleBackoff = Math.max(0, obstacleBackoff - REFRESH_TICKS);
            return;
        }
        Vec3 destination;
        if (mode == Mode.RETURNING) {
            destination = home;
        } else {
            if (points.isEmpty()) { mode = Mode.IDLE; return; }
            index = Math.floorMod(index, points.size());
            destination = points.get(index);
        }
        if (!valid(bird, destination)) { pause(bird); return; }
        // A stalled navigation controller must not keep reissuing the same unsafe command.
        NavigationModule navigation = bird.getBirdModules().require("navigation", NavigationModule.class);
        // Waiting at a waypoint is intentional: do not classify it as a stalled flight.
        boolean atDestination = detour == null && NavigationModule.reached(bird, destination, ARRIVAL_SQUARED);
        if (atDestination) progress.reset();
        boolean stuck = !atDestination && (navigation.isStalled() || progress.sample(
                bird.getX(), bird.getY(), bird.getZ(), bird.tickCount));
        if (stuck && !NavigationModule.reached(bird, destination, ARRIVAL_SQUARED)) {
            detour = null;
            navigation.clearTarget();
            progress.reset();
            recoveryAttempts++;
            bird.setDeltaMovement(Vec3.ZERO);
            if (recoveryAttempts >= MAX_RECOVERY_ATTEMPTS) { pause(bird); return; }
            cooldown = RECOVERY_BACKOFF_TICKS;
            return;
        }
        // Reaching an intermediate detour is NOT reaching the user waypoint.
        if (detour != null && NavigationModule.reached(bird, detour, ARRIVAL_SQUARED)) detour = null;
        if (detour == null && NavigationModule.reached(bird, destination, ARRIVAL_SQUARED)) {
            bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
            if (mode == Mode.RETURNING) {
                mode = Mode.IDLE;
                bird.getBirdModules().require("autonomy", AutonomyModule.class).returned();
                return;
            }
            if (waiting < WAIT_TICKS) { waiting += REFRESH_TICKS; return; }
            waiting = 0;
            recoveryAttempts = 0;
            progress.reset();
            if (!repeat && index == points.size() - 1) {
                mode = Mode.IDLE;
                bird.getBirdModules().require("autonomy", AutonomyModule.class).routeCompleted();
                return;
            }
            index = (index + 1) % points.size();
            destination = points.get(index);
            detourFailures = 0;
            detour = null;
        }
        // Server validates both legs of any temporary detour before commanding flight.
        // If an unloaded corridor or blocked route cannot be resolved, hold position.
        if (detour == null) {
            Vec3 delta = destination.subtract(bird.position());
            Vec3 leg = delta.lengthSqr() > PLANNING_LEG * PLANNING_LEG
                    ? bird.position().add(delta.normalize().scale(PLANNING_LEG)) : destination;
            PatrolDetourPlanner.Result plan = PatrolDetourPlanner.plan(bird, bird.position(), leg);
            if (plan.status() == PatrolDetourPlanner.Status.DETOUR) {
                detour = plan.waypoint();
            } else if (plan.status() != PatrolDetourPlanner.Status.CLEAR) {
                retryObstacle(bird, navigation);
                return;
            } else if (leg != destination) {
                detour = leg;
            }
        } else {
            // Revalidate the immediate leg in case blocks have changed since planning.
            if (PatrolDetourPlanner.corridor(bird, bird.position(), detour) != PatrolDetourPlanner.Status.CLEAR) {
                retryObstacle(bird, navigation);
                return;
            }
        }
        if (bird.getBirdModules().require("flight", FlightModule.class).flyTo(bird, detour != null ? detour : destination)) {
            navigation.markTransientTarget();
        } else {
            retryObstacle(bird, navigation);
        }
    }

    private void retryObstacle(ReconBirdEntity bird, NavigationModule navigation) {
        detour = null;
        navigation.clearTarget();
        bird.setDeltaMovement(Vec3.ZERO);
        progress.reset();
        detourFailures++;
        obstacleBackoff = Math.min(60, detourFailures * 10);
        if (detourFailures >= MAX_OBSTACLE_FAILURES) pause(bird);
    }

    @Override public void save(CompoundTag tag) {
        tag.putString("Mode", mode.name());
        tag.putInt("Index", index);
        tag.putBoolean("Repeat", repeat);
        tag.putInt("Waiting", waiting);
        if (home != null) tag.put("Home", vecTag(home));
        if (homeDimension != null) tag.putString("HomeDimension", homeDimension);
        if (patrolDimension != null) tag.putString("PatrolDimension", patrolDimension);
        ListTag route = new ListTag();
        for (Vec3 point : points) route.add(vecTag(point));
        tag.put("Route", route);
    }

    @Override public void load(CompoundTag tag) {
        mode = Mode.IDLE;
        points.clear();
        routeRevision++;
        home = tag.contains("Home", Tag.TAG_COMPOUND) ? readVec(tag.getCompound("Home")) : null;
        homeDimension = tag.contains("HomeDimension", Tag.TAG_STRING) ? tag.getString("HomeDimension") : null;
        patrolDimension = tag.contains("PatrolDimension", Tag.TAG_STRING) ? tag.getString("PatrolDimension") : null;
        ListTag route = tag.getList("Route", Tag.TAG_COMPOUND);
        boolean malformedRoute = route.size() > MAX_POINTS;
        for (int i = 0; i < route.size() && i < MAX_POINTS; i++) {
            Vec3 point = readVec(route.getCompound(i));
            if (validCoordinates(point)) points.add(point);
            else malformedRoute = true;
        }
        try { mode = Mode.valueOf(tag.getString("Mode")); }
        catch (IllegalArgumentException ignored) { mode = Mode.IDLE; }
        if (mode == Mode.RETURNING && !validCoordinates(home)) mode = Mode.IDLE;
        if (mode == Mode.PATROL && points.isEmpty()) mode = Mode.IDLE;
        if (mode == Mode.PATROL && (malformedRoute || patrolDimension == null)) mode = Mode.PAUSED;
        if (mode == Mode.RETURNING && homeDimension == null) mode = Mode.PAUSED;
        waitingForOwner = false;
        index = points.isEmpty() ? 0 : Math.floorMod(tag.getInt("Index"), points.size());
        cooldown = 0;
        repeat = !tag.contains("Repeat") || tag.getBoolean("Repeat");
        waiting = Math.clamp(tag.getInt("Waiting"), 0, WAIT_TICKS);
        detour = null;
        detourFailures = 0;
        obstacleBackoff = 0;
        recoveryAttempts = 0;
        progress.reset();
    }

    private boolean inHomeDimension(ReconBirdEntity bird) {
        return bird.level().dimension().location().toString().equals(homeDimension);
    }

    private static CompoundTag vecTag(Vec3 v) {
        CompoundTag t = new CompoundTag();
        t.putDouble("X", v.x); t.putDouble("Y", v.y); t.putDouble("Z", v.z);
        return t;
    }
    private static Vec3 readVec(CompoundTag t) {
        if (!t.contains("X", Tag.TAG_ANY_NUMERIC) || !t.contains("Y", Tag.TAG_ANY_NUMERIC)
                || !t.contains("Z", Tag.TAG_ANY_NUMERIC)) return null;
        return new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
    }
    private static boolean validCoordinates(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z)
                && Math.abs(v.x) < 30000000 && Math.abs(v.z) < 30000000 && Math.abs(v.y) < 4096;
    }
    static boolean valid(ReconBirdEntity bird, Vec3 v) {
        return validCoordinates(v) && v.y >= bird.level().getMinBuildHeight() + 1
                && v.y < bird.level().getMaxBuildHeight() - 1
                && bird.position().distanceToSqr(v) <= 256 * 256;
    }
}
