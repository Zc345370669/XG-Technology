package dev.arglasses.ballistic;

import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/** Each simulated tick is a linear segment. Solve the speed constraint inside that segment. */
public final class GameIntercept {
    public record Solution(double ticks, Vec3 intercept, Vec3 direction) {}
    public record Arcs(Solution low, Solution high) {}

    private GameIntercept() {}

    public static Optional<Solution> solve(Vec3 origin, Vec3 target, Vec3 targetVelocity, Vec3 inherited,
                                           Ballistics.Parameters physics, int maxTicks) {
        var result = find(origin, target, targetVelocity, inherited, physics, maxTicks, false);
        return result == null ? Optional.empty() : Optional.of(result.low);
    }

    public static Optional<Arcs> arcs(Vec3 origin, Vec3 target, Vec3 targetVelocity, Vec3 inherited,
                                      Ballistics.Parameters physics, int maxTicks) {
        return Optional.ofNullable(find(origin, target, targetVelocity, inherited, physics, maxTicks, true));
    }

    private static Arcs find(Vec3 origin, Vec3 target, Vec3 movement, Vec3 inherited,
                             Ballistics.Parameters physics, int maxTicks, boolean multiple) {
        if (!physics.supported() || !Ballistics.finite(origin) || !Ballistics.finite(target)
                || !Ballistics.finite(movement) || !Ballistics.finite(inherited)
                || maxTicks <= 0 || maxTicks > 120) return null;
        Vec3 base = target.subtract(origin);
        double scale = 0, launch = 1, drop = 0, falling = 0;
        double speedSquared = physics.muzzleSpeed() * physics.muzzleSpeed();
        Solution low = null, high = null;
        double lastTime = -1;
        for (int tick = 0; tick < maxTicks; tick++) {
            Vec3 constant = base.add(movement.scale(tick)).subtract(inherited.scale(scale)).add(0, -drop, 0);
            Vec3 slope = movement.subtract(inherited.scale(launch)).add(0, -falling, 0);
            double a = slope.lengthSqr() - speedSquared * launch * launch;
            double b = 2 * (constant.dot(slope) - speedSquared * scale * launch);
            double c = constant.lengthSqr() - speedSquared * scale * scale;
            double left = Double.NaN, right = Double.NaN;
            if (Math.abs(a) < 1e-11) {
                if (Math.abs(b) > 1e-11) left = -c / b;
            } else {
                double disc = b * b - 4 * a * c;
                if (disc >= 0) {
                    double q = -.5 * (b + Math.copySign(Math.sqrt(disc), b));
                    double r1 = q / a;
                    double r2 = q == 0 ? r1 : c / q;
                    left = Math.min(r1, r2);
                    right = Math.max(r1, r2);
                }
            }
            for (int root = 0; root < 2; root++) {
                double fraction = root == 0 ? left : right;
                double time = tick + fraction;
                if (!(fraction >= 0 && fraction <= 1 && time > .001 && time - lastTime > .001)) continue;
                Vec3 direction = constant.add(slope.scale(fraction)).normalize();
                var solution = new Solution(time, target.add(movement.scale(time)), direction);
                if (!multiple) return new Arcs(solution, null);
                double pitch = FlightCue.elevation(direction);
                if (low == null || pitch < FlightCue.elevation(low.direction)) low = solution;
                if (high == null || pitch > FlightCue.elevation(high.direction)) high = solution;
                lastTime = time;
            }
            scale += launch;
            launch *= physics.drag();
            drop += falling;
            falling = falling * physics.drag() - physics.gravity();
        }
        if (low == null) return null;
        return new Arcs(low, high == low || FlightCue.elevation(high.direction) - FlightCue.elevation(low.direction) < .2 ? null : high);
    }
}
