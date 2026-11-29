package dev.arglasses.ballistic;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/** Client-only prediction in blocks and game ticks. Never mutates a target or a projectile. */
public final class RealtimeIntercept {
    public record Flight(double speed, double gravity, double retention, double forwardAcceleration,
                         int lifetime, double range) {
        public boolean valid() {
            return finite(speed, gravity, retention, forwardAcceleration, range)
                    && speed > 0 && speed <= 256 && gravity >= 0 && gravity <= 4
                    && retention > 0 && retention <= 1 && forwardAcceleration >= 0 && forwardAcceleration <= 16
                    && lifetime > 0 && lifetime <= 240 && range > 0 && range <= 8192;
        }
    }

    public record Launch(Vec3 origin, Vec3 bore, Vec3 inherited, Flight flight) {
        public boolean valid() {
            return Ballistics.finite(origin) && Ballistics.finite(bore) && bore.lengthSqr() > .5
                    && Ballistics.finite(inherited) && flight != null && flight.valid();
        }
    }

    /** Acceleration is evaluated briefly, then the last modeled velocity is held. */
    public record Motion(Vec3 position, Vec3 velocity, Vec3 acceleration, double accelerationTicks) {
        public Vec3 at(double t) {
            double a = Math.min(t, accelerationTicks);
            return position.add(velocity.scale(t)).add(acceleration.scale(a * (t - .5 * a)));
        }
        boolean valid() {
            return Ballistics.finite(position) && Ballistics.finite(velocity) && Ballistics.finite(acceleration)
                    && Double.isFinite(accelerationTicks) && accelerationTicks >= 0 && accelerationTicks <= 32;
        }
    }
    public record Solution(Vec3 direction, Vec3 intercept, double ticks, double gravitationalDrop) {}

    private RealtimeIntercept() {}

    /** Each quarter tick tests the launch-speed constraint. Bisect the earliest bracket,
     * using the same move-then-update order as the forward trajectory. */
    public static Optional<Solution> solve(Launch shot, Motion target) {
        if (!shot.valid() || !target.valid()) return Optional.empty();
        Flight f = shot.flight;
        Vec3 start = target.position.subtract(shot.origin);
        double base = 0, inherit = 0, drop = 0;
        double speed = f.speed, retain = 1, falling = 0;
        for (int tick = 0; tick < f.lifetime && base <= f.range; tick++) {
            double previous = 0;
            double error = residual(shot, target, start, tick, base, inherit, drop);
            for (int step = 1; step <= 4; step++) {
                double fraction = step * .25;
                double next = residual(shot, target, start, tick + fraction, base + speed * fraction,
                        inherit + retain * fraction, drop + falling * fraction);
                if (error > 0 && next <= 0) {
                    double low = previous, high = fraction;
                    for (int i = 0; i < 18; i++) {
                        double mid = (low + high) * .5;
                        if (residual(shot, target, start, tick + mid, base + speed * mid,
                                inherit + retain * mid, drop + falling * mid) > 0) low = mid;
                        else high = mid;
                    }
                    double time = tick + high;
                    Vec3 hit = target.at(time);
                    if (time <= .001 || base + speed * high > f.range || hit.distanceToSqr(shot.origin) > f.range * f.range)
                        return Optional.empty();
                    Vec3 direction = hit.subtract(shot.origin).subtract(shot.inherited.scale(inherit + retain * high))
                            .add(0, -(drop + falling * high), 0).normalize();
                    if (direction.lengthSqr() > .5)
                        return Optional.of(new Solution(direction, hit, time, -(drop + falling * high)));
                }
                previous = fraction;
                error = next;
            }
            base += speed;
            inherit += retain;
            drop += falling;
            speed = speed * f.retention + f.forwardAcceleration;
            retain *= f.retention;
            falling = falling * f.retention - f.gravity;
        }
        return Optional.empty();
    }

    private static double residual(Launch shot, Motion target, Vec3 start, double tick, double distance,
                                   double inherit, double drop) {
        double a = Math.min(tick, target.accelerationTicks);
        double q = a * (tick - .5 * a);
        double x = start.x + target.velocity.x * tick + target.acceleration.x * q - shot.inherited.x * inherit;
        double y = start.y + target.velocity.y * tick + target.acceleration.y * q - shot.inherited.y * inherit - drop;
        double z = start.z + target.velocity.z * tick + target.acceleration.z * q - shot.inherited.z * inherit;
        return x*x + y*y + z*z - distance*distance;
    }

    public static Vec3 advanceVelocity(Flight flight, Vec3 direction, Vec3 velocity) {
        return velocity.scale(flight.retention).add(direction.scale(flight.forwardAcceleration)).add(0, -flight.gravity, 0);
    }

    /** On-demand analysis. The combat HUD does not generate or draw a trajectory. */
    public static List<Vec3> trajectory(Launch shot, Vec3 direction, double ticks) {
        if (!shot.valid() || !Ballistics.finite(direction) || direction.lengthSqr() <= .5
                || !Double.isFinite(ticks) || ticks <= 0) return List.of();
        double end = Math.min(shot.flight.lifetime, ticks);
        var path = new ArrayList<Vec3>((int)Math.ceil(end) + 1);
        Vec3 aim = direction.normalize();
        Vec3 pos = shot.origin;
        Vec3 velocity = aim.scale(shot.flight.speed).add(shot.inherited);
        path.add(pos);
        double range = shot.flight.range * shot.flight.range;
        for (int n = 0; n < end; n++) {
            pos = pos.add(velocity.scale(Math.min(1,end-n)));
            if (pos.distanceToSqr(shot.origin) > range) break;
            path.add(pos);
            velocity = advanceVelocity(shot.flight,aim,velocity);
        }
        return List.copyOf(path);
    }

    private static boolean finite(double a,double b,double c,double d,double e) {
        return Double.isFinite(a)&&Double.isFinite(b)&&Double.isFinite(c)&&Double.isFinite(d)&&Double.isFinite(e);
    }
}
