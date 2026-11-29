package dev.arglasses.reconbird;

import dev.arglasses.reconbird.module.BirdModuleManager;
import dev.arglasses.reconbird.module.core.OwnershipModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import dev.arglasses.reconbird.module.navigation.OwnerFollowModule;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import java.util.UUID;

/** Uses Minecraft's actual CompoundTag without booting a world. */
public final class ModulePersistenceTest {
    public static void main(String[] args) {
        UUID owner = new UUID(42, 21);
        CompoundTag root = new CompoundTag();
        root.put("ownership", new CompoundTag());
        root.getCompound("ownership").putUUID("Owner", owner);
        root.put("flight", new CompoundTag());
        root.getCompound("flight").putString("State", "PERCHED");
        root.getCompound("flight").putInt("TicksInState", 400);
        root.getCompound("flight").putInt("ThrowTicks", 7);
        root.put("shoulder_perch", new CompoundTag());
        root.getCompound("shoulder_perch").putBoolean("WasPerched", true);
        root.getCompound("shoulder_perch").putBoolean("RightShoulder", true);
        root.put("owner_follow", new CompoundTag());
        root.getCompound("owner_follow").putBoolean("Enabled", true);
        root.put("patrol_return", new CompoundTag());
        root.getCompound("patrol_return").putString("Mode", "RETURNING");
        root.put("navigation", new CompoundTag());
        root.getCompound("navigation").putBoolean("HasTarget", true);
        root.getCompound("navigation").putDouble("X", Double.NaN);
        root.getCompound("navigation").putDouble("Y", 70);
        root.getCompound("navigation").putDouble("Z", -1);
        root.put("optional_module", new CompoundTag());
        root.getCompound("optional_module").putString("Payload", "preserve");

        BirdModuleManager manager = new BirdModuleManager(null);
        OwnershipModule ownership = new OwnershipModule();
        FlightModule flight = new FlightModule();
        ShoulderPerchModule shoulder = new ShoulderPerchModule();
        OwnerFollowModule follow = new OwnerFollowModule();
        PatrolReturnModule patrol = new PatrolReturnModule();
        NavigationModule navigation = new NavigationModule();
        manager.register(ownership);
        manager.register(flight);
        manager.register(shoulder);
        manager.register(follow);
        manager.register(patrol);
        manager.register(navigation);
        manager.load(root);
        check(owner.equals(ownership.ownerId()), "owner restored");
        check(flight.state() == FlightState.GROUNDED && flight.ticksInState() == 0, "perched flight reset");
        check(!shoulder.isPerched() && follow.enabled(), "persistent settings restored without attachment");
        check(patrol.mode() == PatrolReturnModule.Mode.IDLE, "return without home rejected");
        check(!navigation.hasTarget(), "non-finite target rejected");
        CompoundTag saved = new CompoundTag();
        manager.save(saved);
        check(owner.equals(saved.getCompound("ownership").getUUID("Owner")), "owner round trip");
        check(saved.getCompound("flight").getInt("ThrowTicks") == 0, "throw reset");
        check(saved.getCompound("shoulder_perch").getBoolean("RightShoulder"), "side preference preserved");
        check(saved.getCompound("optional_module").equals(root.getCompound("optional_module")), "unknown module preserved");
        CompoundTag route = new CompoundTag();
        route.putString("Mode", "PATROL");
        route.putString("PatrolDimension", "minecraft:overworld");
        route.putInt("Index", -1);
        ListTag waypoints = new ListTag();
        for (int x : new int[]{2, 7}) {
            CompoundTag point = new CompoundTag();
            point.putDouble("X", x);
            point.putDouble("Y", 80);
            point.putDouble("Z", 30);
            waypoints.add(point);
        }
        route.put("Route", waypoints);
        patrol.load(route);
        check(patrol.mode() == PatrolReturnModule.Mode.PATROL && patrol.waypointIndex() == 1
                && patrol.currentWaypoint().x == 7, "dimension-bound patrol and clamped index restored");
        CompoundTag patrolSaved = new CompoundTag();
        patrol.save(patrolSaved);
        check("minecraft:overworld".equals(patrolSaved.getString("PatrolDimension")), "dimension round trip");
        route.remove("PatrolDimension");
        patrol.load(route);
        check(patrol.mode() == PatrolReturnModule.Mode.PAUSED && patrol.waypointCount() == 2,
                "legacy dimension-independent route kept without auto execution");
        route.putString("PatrolDimension", "minecraft:overworld");
        waypoints.getCompound(0).remove("X");
        patrol.load(route);
        check(patrol.mode() == PatrolReturnModule.Mode.PAUSED && patrol.waypointCount() == 1,
                "malformed route paused safely");
        System.out.println("ModulePersistenceTest: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
