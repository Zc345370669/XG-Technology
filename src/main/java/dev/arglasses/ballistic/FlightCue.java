package dev.arglasses.ballistic;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Forward shot sample on the moving range plane of the observed Minecraft target. */
public final class FlightCue {
    public record Sample(Vec3 point, double ticks) {}

    private FlightCue() {}

    public static Sample atTargetRange(Vec3 origin, List<Vec3> path, double lastTick, Vec3 target, Vec3 targetMotion) {
        if (!Ballistics.finite(targetMotion)) return null;
        return onMovingPlane(origin,path,lastTick,target,targetMotion::scale);
    }

    static Sample onMovingPlane(Vec3 origin,List<Vec3> path,double lastTick,Vec3 target,
                                java.util.function.DoubleFunction<Vec3> motion) {
        if (!Ballistics.finite(origin) || !Ballistics.finite(target)) return null;
        Vec3 bearing = target.subtract(origin).multiply(1, 0, 1);
        double range = bearing.length();
        if (range < .4) return null;
        bearing = bearing.scale(1 / range);
        Vec3 previous = origin;
        double oldDistance = -range;
        for (int i = 0; i < path.size(); i++) {
            var point = path.get(i);
            double time = i == path.size() - 1 ? lastTick : i + 1;
            double distance = point.subtract(origin).dot(bearing) - range - motion.apply(time).dot(bearing);
            if (distance >= 0 && distance > oldDistance) {
                double fraction = -oldDistance / (distance - oldDistance);
                return new Sample(previous.lerp(point, fraction), i + (time - i) * fraction);
            }
            previous = point;
            oldDistance = distance;
        }
        return null;
    }

    static double elevation(Vec3 direction) {
        return Math.toDegrees(Math.atan2(direction.y, Math.hypot(direction.x, direction.z)));
    }
}
