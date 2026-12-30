package dev.arglasses.physics;

import dev.arglasses.api.MovingPlatformPhysics;
import dev.arglasses.ballistic.Ballistics;
import dev.arglasses.ballistic.RealtimeIntercept;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** 将弹丸来源、环境受力与武器挂点分开解析，求解结果仅供客户端显示。 */
public final class BallisticPredictor {
    public enum Source { VANILLA, TACZ_SAMPLE, SUPERB_WARFARE, REGISTERED_WEAPON }
    private static final CopyOnWriteArrayList<PhysicsEnvironmentAdapter> ENVIRONMENTS = new CopyOnWriteArrayList<>();
    private BallisticPredictor() {}

    /** 注册首选的可信受力提供方，返回关闭句柄以便模块卸载。 */
    public static AutoCloseable registerEnvironment(PhysicsEnvironmentAdapter adapter) {
        if (!ENVIRONMENTS.addIfAbsent(Objects.requireNonNull(adapter))) throw new IllegalStateException("Adapter already registered");
        return () -> ENVIRONMENTS.remove(adapter);
    }

    /** 已声明但无效的数据、提供方异常均中止精确预测。没有匹配项时沿用已核实的原始受力。 */
    public static Optional<RealtimeIntercept.Launch> resolve(PhysicsEnvironmentAdapter.Context context,
                                                               RealtimeIntercept.Launch launch) {
        if (!launch.valid()) return Optional.empty();
        var mode = GravityMode.active();
        // 原版模式只采用宿主武器参数，不把动态结构重力套到普通抛射物上。
        if (mode == GravityMode.VANILLA) return Optional.of(launch);
        boolean changed = false;
        for (var adapter : ENVIRONMENTS) {
            try {
                var forces = adapter.projectileForces(context);
                if (forces.isEmpty()) continue;
                changed = true;
                var force = forces.get();
                var nativeFlight = launch.flight();
                var flight = new RealtimeIntercept.Flight(nativeFlight.speed(), force.gravity(), force.retention(),
                        nativeFlight.forwardAcceleration(), nativeFlight.lifetime(), nativeFlight.range());
                return flight.valid() ? Optional.of(new RealtimeIntercept.Launch(
                        launch.origin(), launch.bore(), launch.inherited(), flight)) : Optional.empty();
            } catch (RuntimeException | LinkageError failure) {
                return Optional.empty();
            }
        }
        // 动态模式没有可靠结构数据时隐藏预测，而不是假装已完成适配。
        if (mode == GravityMode.DYNAMIC && !changed) return Optional.empty();
        return Optional.of(launch);
    }

    public static Optional<Ballistics.Parameters> gravityAndDrag(PhysicsEnvironmentAdapter.Context context,
                                                                  Ballistics.Parameters parameters, int life) {
        var base = new RealtimeIntercept.Flight(parameters.muzzleSpeed(), parameters.gravity(), parameters.drag(), 0, life, 512);
        var launch = new RealtimeIntercept.Launch(context.launchPoint(), new net.minecraft.world.phys.Vec3(0, 0, 1),
                net.minecraft.world.phys.Vec3.ZERO, base);
        return resolve(context, launch).map(result -> new Ballistics.Parameters(result.flight().speed(),
                result.flight().gravity(), result.flight().retention())).filter(Ballistics.Parameters::supported);
    }

    /**
     * 采用宿主已验证的发射规律。只有明确的挂点提供方可以替换世界矩阵及继承速度。
     * 载具角速度可以进入挂点速度，始终独立于弹丸重力。
     */
    public static Optional<RealtimeIntercept.Launch> mounted(Level world, Entity operator, Entity entity, String weapon,
                                                             String projectile, RealtimeIntercept.Launch nativeLaunch) {
        var mapped = MovingPlatformPhysics.sampleWeapon(operator, entity, weapon, projectile).map(point ->
                new RealtimeIntercept.Launch(point.origin(), point.direction().normalize(), point.inheritedVelocity(),
                        nativeLaunch.flight())).filter(RealtimeIntercept.Launch::valid).orElse(nativeLaunch);
        var id = ResourceLocation.tryParse(projectile);
        if (id == null) return Optional.empty();
        return resolve(new PhysicsEnvironmentAdapter.Context(world, Source.SUPERB_WARFARE, id, mapped.origin()), mapped);
    }

    /** 使用与运动轨迹一致的逐刻方程，安全地处理越界或无解。 */
    public static Optional<RealtimeIntercept.Solution> intercept(RealtimeIntercept.Launch launch, RealtimeIntercept.Motion target) {
        return RealtimeIntercept.solve(launch, target);
    }
}
