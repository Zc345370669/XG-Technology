package dev.arglasses.physics;

import dev.arglasses.api.MovingPlatformPhysics.Hardpoint;
import dev.arglasses.api.MovingPlatformPhysics.Inheritance;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Create 6.0.x 移动结构接口。武器方必须传入实际结构及本地炮口数据。 */
public final class CreatePlatform {
    private static final String TYPE = "com.simibubi.create.content.contraptions.AbstractContraptionEntity";
    private static final Vec3 X = new Vec3(1, 0, 0), Y = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);
    private static final ClassValue<Optional<Method>> TRANSFORMS = new ClassValue<>() {
        @Override protected Optional<Method> computeValue(Class<?> candidate) {
            for (Class<?> parent = candidate; parent != null; parent = parent.getSuperclass()) {
                if (!parent.getName().equals(TYPE)) continue;
                try {
                    return Optional.of(parent.getMethod("toGlobalVector", Vec3.class, float.class, boolean.class));
                } catch (NoSuchMethodException | LinkageError unavailable) {
                    return Optional.empty();
                }
            }
            return Optional.empty();
        }
    };

    private CreatePlatform() {}

    public static Optional<Hardpoint> sample(Entity platform, Vec3 localMuzzle, Vec3 localDirection, Inheritance inheritance) {
        if (platform == null || !platform.isAlive()) return Optional.empty();
        Method transform = TRANSFORMS.get(platform.getClass()).orElse(null);
        if (transform == null) return Optional.empty();
        try {
            Vec3 origin = transform(transform, platform, Vec3.ZERO, false);
            Vec3 previous = transform(transform, platform, Vec3.ZERO, true);
            Vec3 right = transform(transform, platform, X, false).subtract(origin);
            Vec3 up = transform(transform, platform, Y, false).subtract(origin);
            Vec3 forward = transform(transform, platform, Z, false).subtract(origin);
            Vec3 oldRight = transform(transform, platform, X, true).subtract(previous);
            Vec3 oldUp = transform(transform, platform, Y, true).subtract(previous);
            Vec3 oldForward = transform(transform, platform, Z, true).subtract(previous);
            var pose = PlatformMotion.pose(platform.level().dimension(),
                    new PlatformMotion.Frame(previous, oldRight, oldUp, oldForward),
                    new PlatformMotion.Frame(origin, right, up, forward));
            return Optional.of(new Hardpoint(pose, localMuzzle, localDirection, inheritance));
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException | LinkageError unavailable) {
            return Optional.empty();
        }
    }

    private static Vec3 transform(Method method, Entity entity, Vec3 local, boolean previous)
            throws IllegalAccessException, InvocationTargetException {
        return (Vec3) method.invoke(entity, local, previous ? 0f : 1f, previous);
    }
}
