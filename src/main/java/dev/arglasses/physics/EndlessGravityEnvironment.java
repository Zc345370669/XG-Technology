package dev.arglasses.physics;

import com.mojang.logging.LogUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * 读取 Endless Gravity 1.3.1 公开 API 中实际作用于原版箭的末地重力。
 * 引擎在箭的每刻更新结束后增加 Y 速度；预测从原版向下重力扣除同一偏移。
 * 这里只接入已核实的固定环境，结构重力、随高度变化的大气及模组炮弹仍使用各自适配。
 */
public final class EndlessGravityEnvironment implements PhysicsEnvironmentAdapter {
    private final Method readContext;
    private final Method applicable;
    private final Method source;
    private final Method offset;
    private final Method immune;
    // 实体仅供查询，永不加入世界、从不在渲染路径上刻更新。弱引用避免跨世界持有场景。
    private final ThreadLocal<WeakReference<AbstractArrow>> probes = new ThreadLocal<>();
    private boolean reportedFailure;

    private EndlessGravityEnvironment(Class<?> api) throws ReflectiveOperationException {
        readContext = api.getMethod("getGravityContext", Entity.class);
        var context = readContext.getReturnType();
        applicable = context.getMethod("applicable");
        source = context.getMethod("source");
        offset = context.getMethod("offset");
        immune = api.getMethod("isGravityImmune", Entity.class);
        if (immune.getReturnType()!=boolean.class || applicable.getReturnType()!=boolean.class
                || !source.getReturnType().isEnum() || offset.getReturnType()!=double.class)
            throw new NoSuchMethodException("GravityApi context signature");
    }

    /** 仅在已核对的依赖版本存在时注册。默认启动不解析第三方类。 */
    public static void registerSupported() {
        var mod = ModList.get().getModContainerById("endless_gravity");
        if (mod.isEmpty()) return;
        String version = mod.get().getModInfo().getVersion().toString();
        try {
            var api = Class.forName("dinner.dev.endless_gravity.api.GravityApi");
            if (api.getField("API_VERSION").getInt(null) != 1) {
                LogUtils.getLogger().warn("Endless Gravity: unexpected projectile API version");
                return;
            }
            BallisticPredictor.registerEnvironment(new EndlessGravityEnvironment(api));
            LogUtils.getLogger().info("Endless Gravity: registered vanilla End arrow gravity adapter for {}", version);
        } catch (ReflectiveOperationException | LinkageError failure) {
            LogUtils.getLogger().warn("Endless Gravity projectile API unavailable", failure);
        }
    }

    @Override
    public Optional<Forces> projectileForces(Context context) {
        var world = context.world();
        if (world.dimension() != Level.END || context.source() != BallisticPredictor.Source.VANILLA) return Optional.empty();
        EntityType<? extends AbstractArrow> type;
        if (EntityType.getKey(EntityType.ARROW).equals(context.projectile())) type = EntityType.ARROW;
        else if (EntityType.getKey(EntityType.SPECTRAL_ARROW).equals(context.projectile())) type = EntityType.SPECTRAL_ARROW;
        else return Optional.empty();
        var pos = BlockPos.containing(context.launchPoint());
        if (!world.hasChunkAt(pos) || !world.getFluidState(pos).isEmpty()) return Optional.empty();
        var holder = probes.get();
        var arrow = holder == null ? null : holder.get();
        if (arrow == null || arrow.level() != world || arrow.getType() != type) {
            arrow = type.create(world);
            if (arrow == null) return Optional.empty();
            probes.set(new WeakReference<>(arrow));
        }
        arrow.setPos(context.launchPoint());
        try {
            if ((boolean)immune.invoke(null, arrow)) return Optional.empty();
            Object sample = readContext.invoke(null, arrow);
            if (sample == null || !(boolean)applicable.invoke(sample)
                    || !"END".equals(((Enum<?>)source.invoke(sample)).name())) return Optional.empty();
            double gravity = arrow.getGravity() - (double)offset.invoke(sample);
            // Arrow 的空气拖曳保留原版步进值。负重力仍由求解器统一拒绝。
            return Optional.of(new Forces(gravity, 0.99f));
        } catch (ReflectiveOperationException | LinkageError failure) {
            if (!reportedFailure) {
                reportedFailure = true;
                LogUtils.getLogger().warn("Endless Gravity failed to report projectile forces", failure);
            }
            throw new IllegalStateException("External projectile gravity unavailable", failure);
        }
    }
}
