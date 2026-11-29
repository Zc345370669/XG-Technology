package dev.arglasses.ballistic;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.player.Player;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Contracts for integrations that can supply exact projectile parameters. */
public final class Ballistics {
    private static final Map<Item, WeaponAdapter> WEAPONS = new ConcurrentHashMap<>();

    private static final Map<Item, FlightAdapter> MODELS = new ConcurrentHashMap<>();
    private static final java.util.concurrent.CopyOnWriteArrayList<ArtilleryAdapter> ARTILLERY = new java.util.concurrent.CopyOnWriteArrayList<>();

    private Ballistics() {}

    public enum Mechanism { HITSCAN, FLIGHT, UNKNOWN }

    /** Linear per-tick flight in Minecraft air. The adapter supplies effective, post-modifier values. */
    public record Flight(Mechanism mechanism, Parameters physics, int maxTicks, boolean inheritsMotion) {
        public boolean canPredict() {
            return mechanism == Mechanism.FLIGHT && physics != null && physics.supported() && maxTicks > 0 && maxTicks <= 120;
        }
    }

    public record Mount(Vec3 origin, Vec3 direction, Flight flight, Vec3 inheritedVelocity) {
        public Mount(Vec3 origin, Vec3 direction, Flight flight) {
            this(origin, direction, flight, null);
        }

        /** 载具与乘员速度可能不同。需要继承速度时，由适配器提供弹丸实际继承的分量。 */
        Vec3 launchInheritance() {
            return flight.inheritsMotion ? inheritedVelocity : Vec3.ZERO;
        }

        boolean supported() {
            return finite(origin) && finite(direction) && direction.lengthSqr() > .0001
                    && flight != null && flight.canPredict() && flight.physics.gravity > 0
                    && finite(launchInheritance());
        }
    }

    @FunctionalInterface
    public interface FlightAdapter {
        Optional<Flight> read(Player player, ItemStack weapon, int useTicks);
    }

    @FunctionalInterface
    public interface ArtilleryAdapter {
        Optional<Mount> read(Player player);
    }

    public static AutoCloseable registerFlight(Item item, FlightAdapter adapter) {
        if (MODELS.putIfAbsent(Objects.requireNonNull(item), Objects.requireNonNull(adapter)) != null) {
            throw new IllegalStateException("Item already has a flight adapter");
        }
        return () -> MODELS.remove(item, adapter);
    }

    /** Register a read-only provider for an actively controlled, loaded Minecraft mount. */
    public static AutoCloseable registerArtillery(ArtilleryAdapter adapter) {
        ARTILLERY.add(Objects.requireNonNull(adapter));
        return () -> ARTILLERY.remove(adapter);
    }

    static Optional<Mount> mount(Player player) {
        for (var adapter : ARTILLERY) {
            var result = adapter.read(player).filter(Mount::supported);
            if (result.isPresent()) return result;
        }
        return Optional.empty();
    }

    static Optional<Flight> flight(Player player, ItemStack stack, int useTicks) {
        var adapter = MODELS.get(stack.getItem());
        if (adapter != null) return adapter.read(player, stack, useTicks);
        return lookup(stack, useTicks).map(physics -> new Flight(Mechanism.FLIGHT, physics, 48, false));
    }

    public static boolean finite(Vec3 vector) {
        return vector != null && Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    public record Parameters(double muzzleSpeed, double gravity, double drag) {
        public boolean supported() {
            return Double.isFinite(muzzleSpeed) && muzzleSpeed > 0 && muzzleSpeed <= 256
                    && Double.isFinite(gravity) && gravity >= 0 && gravity <= 2
                    && Double.isFinite(drag) && drag > 0 && drag <= 1;
        }
    }
    public record Aim(Vec3 origin, Vec3 direction, int level) {}
    public record Target(Vec3 position, Vec3 velocity) {}

    @FunctionalInterface
    public interface WeaponAdapter {
        Optional<Parameters> parameters(ItemStack weapon, int useTicks);
    }
    @FunctionalInterface
    public interface TargetPredictor {
        Optional<Vec3> predict(Target target, double flightTicks);
    }
    @FunctionalInterface
    public interface TrajectorySolver {
        Optional<List<Vec3>> solve(Aim aim, Parameters parameters);
    }
    @FunctionalInterface
    public interface Projection {
        void draw(List<Vec3> points);
    }

    public static Vec3 stepVelocity(Vec3 velocity, Parameters physics) {
        return velocity.scale(physics.drag()).add(0, -physics.gravity(), 0);
    }

    /** Register a verified model for a specific item. Unsupported modes must return empty. */
    public static AutoCloseable register(Item item, WeaponAdapter adapter) {
        Objects.requireNonNull(item);
        Objects.requireNonNull(adapter);
        if (WEAPONS.putIfAbsent(item, adapter) != null) throw new IllegalStateException("Weapon already has an adapter");
        return () -> WEAPONS.remove(item, adapter);
    }

    static Optional<Parameters> lookup(ItemStack weapon, int useTicks) {
        var adapter = WEAPONS.get(weapon.getItem());
        return adapter == null ? Optional.empty() : adapter.parameters(weapon, useTicks).filter(Parameters::supported);
    }

    public static final WeaponAdapter UNVERIFIED = (weapon, ticks) -> Optional.empty();
}
