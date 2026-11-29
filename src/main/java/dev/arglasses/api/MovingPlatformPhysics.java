package dev.arglasses.api;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Opt-in contract for client snapshots of moving platforms. Positions are in blocks and rates per game tick. */
public final class MovingPlatformPhysics {
    private static final CopyOnWriteArrayList<Registration> PROVIDERS = new CopyOnWriteArrayList<>();
    private MovingPlatformPhysics() {}

    public record Pose(ResourceKey<Level> dimension, Vec3 origin, Vec3 right, Vec3 up, Vec3 forward,
                       Vec3 linear, Vec3 angular) {
        public Pose {
            Objects.requireNonNull(dimension);
            if (!finite(origin) || !finite(linear) || !finite(angular) || !unit(right) || !unit(up) || !unit(forward)
                    || Math.abs(right.dot(up)) > .001 || right.cross(up).dot(forward) < .999)
                throw new IllegalArgumentException("Invalid platform pose");
        }
        public Vec3 direction(Vec3 local) {
            return right.scale(local.x).add(up.scale(local.y)).add(forward.scale(local.z));
        }
        public Vec3 position(Vec3 local) { return origin.add(direction(local)); }
        /** World-axis angular velocity in radians/tick. The weapon provider defines inheritance. */
        public Vec3 velocityAt(Vec3 local) { return linear.add(angular.cross(direction(local))); }
        private static boolean unit(Vec3 v) { return finite(v) && Math.abs(v.lengthSqr()-1) < .001; }
        private static boolean finite(Vec3 v) {
            return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
        }
    }
    public enum Inheritance { NONE, LINEAR, AT_MUZZLE }
    public record Hardpoint(Pose pose, Vec3 localPosition, Vec3 localDirection, Inheritance inheritance) {
        public Hardpoint {
            Objects.requireNonNull(pose);
            Objects.requireNonNull(inheritance);
            if (!Pose.finite(localPosition) || !Pose.finite(localDirection)
                    || !Double.isFinite(localDirection.lengthSqr()) || localDirection.lengthSqr() < 1e-8)
                throw new IllegalArgumentException("Invalid platform hardpoint");
        }

        public Vec3 origin() { return pose.position(localPosition); }
        public Vec3 direction() { return pose.direction(localDirection); }
        public Vec3 inheritedVelocity() {
            return switch (inheritance) {
                case NONE -> Vec3.ZERO;
                case LINEAR -> pose.linear;
                case AT_MUZZLE -> pose.velocityAt(localPosition);
            };
        }
    }
    @FunctionalInterface
    public interface Provider { Optional<Hardpoint> sample(Entity operator); }

    public enum Authority { NATIVE_PHYSICS, CONTRAPTION, LEGACY }
    public record Shot(Entity operator, Entity mount, String weapon, String projectile) {}
    @FunctionalInterface
    public interface WeaponProvider { Optional<Hardpoint> sample(Shot shot); }
    private record Registration(Authority authority, WeaponProvider provider, boolean weaponSpecific) {}

    public static AutoCloseable register(Provider provider) {
        return register(Authority.LEGACY, provider);
    }

    public static AutoCloseable register(Authority authority, Provider provider) {
        Objects.requireNonNull(provider);
        return register(new Registration(Objects.requireNonNull(authority), shot -> provider.sample(shot.operator), false));
    }

    /** 仅对精确识别的载具、武器及弹种返回挂载点。继承策略由发射实现决定。 */
    public static AutoCloseable registerWeapon(Authority authority, WeaponProvider provider) {
        return register(new Registration(Objects.requireNonNull(authority), Objects.requireNonNull(provider), true));
    }

    private static synchronized AutoCloseable register(Registration registration) {
        int index = 0;
        while (index < PROVIDERS.size() && PROVIDERS.get(index).authority.compareTo(registration.authority) <= 0) index++;
        PROVIDERS.add(index, registration);
        return () -> unregister(registration);
    }

    private static synchronized void unregister(Registration registration) {
        PROVIDERS.removeIf(current -> current == registration);
    }

    public static Optional<Hardpoint> sample(Entity operator) {
        return sample(new Shot(operator, null, null, null), false);
    }

    public static Optional<Hardpoint> sampleWeapon(Entity operator, Entity mount, String weapon, String projectile) {
        return sample(new Shot(operator, mount, weapon, projectile), true);
    }

    /** 从权威来源中选取第一份有效快照，同时装载的物理模组不会累计速度。 */
    private static Optional<Hardpoint> sample(Shot shot, boolean weaponSpecific) {
        for (var entry : PROVIDERS) {
            if (entry.weaponSpecific != weaponSpecific) continue;
            try {
                var reading = entry.provider.sample(shot);
                if (reading.isPresent() && reading.get().pose.dimension.equals(shot.operator.level().dimension())) return reading;
            } catch (RuntimeException | LinkageError unavailable) {
                // 可选提供方失败时，交还宿主弹道。
            }
        }
        return Optional.empty();
    }
}
