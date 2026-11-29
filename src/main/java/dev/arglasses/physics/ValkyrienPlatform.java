package dev.arglasses.physics;

import dev.arglasses.api.MovingPlatformPhysics.Hardpoint;
import dev.arglasses.api.MovingPlatformPhysics.Inheritance;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Matrix4dc;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** 对已明确由 VS 管理的船厂炮口读取相邻游戏刻物理快照。Clockwork 可复用同一底层来源。 */
public final class ValkyrienPlatform {
    private ValkyrienPlatform() {}

    public static Optional<Hardpoint> sample(Level level, Vec3 shipyardMuzzle, Vec3 shipyardDirection, Inheritance inheritance) {
        var binding = Binding.INSTANCE;
        if (binding == null || shipyardMuzzle == null || shipyardDirection == null) return Optional.empty();
        try {
            Object ship = binding.managing.invoke(null, level, shipyardMuzzle.x, shipyardMuzzle.y, shipyardMuzzle.z);
            if (ship == null) return Optional.empty();
            Object transform = binding.transform.invoke(ship);
            Object previous = binding.previous.invoke(ship);
            if (transform == null || previous == null) return Optional.empty();
            var frame = binding.frame(transform);
            var pose = PlatformMotion.pose(level.dimension(), binding.frame(previous), frame);
            var matrix = (Matrix4dc) binding.matrix.invoke(transform);
            Vec3 muzzle = vector(matrix.transformPosition(new Vector3d(shipyardMuzzle.x, shipyardMuzzle.y, shipyardMuzzle.z)));
            // 船厂位置经完整矩阵处理缩放；方向使用物理旋转，不受比例误差改变。
            return Optional.of(new Hardpoint(pose, frame.local(muzzle.subtract(frame.origin())),
                    shipyardDirection, inheritance));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return Optional.empty();
        }
    }

    private static Vec3 vector(Vector3dc source) {
        return new Vec3(source.x(), source.y(), source.z());
    }

    private record Binding(Method managing, Method transform, Method previous, Method center, Method rotation, Method matrix) {
        static final Binding INSTANCE = bind();

        private PlatformMotion.Frame frame(Object transform) throws ReflectiveOperationException {
            var q = (Quaterniondc) rotation.invoke(transform);
            return new PlatformMotion.Frame(vector((Vector3dc) center.invoke(transform)),
                    vector(q.transform(new Vector3d(1, 0, 0))),
                    vector(q.transform(new Vector3d(0, 1, 0))),
                    vector(q.transform(new Vector3d(0, 0, 1))));
        }

        private static Binding bind() {
            if (!ModList.get().isLoaded("valkyrienskies")) return null;
            try {
                var utils = Class.forName("org.valkyrienskies.mod.common.VSGameUtilsKt");
                var ship = Class.forName("org.valkyrienskies.core.api.ships.Ship");
                var pose = Class.forName("org.valkyrienskies.core.api.ships.properties.ShipTransform");
                return new Binding(utils.getMethod("getShipObjectManagingPos", Level.class, double.class, double.class, double.class),
                        ship.getMethod("getTransform"), ship.getMethod("getPrevTickTransform"), pose.getMethod("getPositionInWorld"),
                        pose.getMethod("getShipToWorldRotation"), pose.getMethod("getShipToWorld"));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
