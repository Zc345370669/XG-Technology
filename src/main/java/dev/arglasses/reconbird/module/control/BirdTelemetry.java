package dev.arglasses.reconbird.module.control;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.navigation.OwnerFollowModule;
import dev.arglasses.reconbird.module.navigation.OwnerRecallModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import net.minecraft.nbt.CompoundTag;

/** Small fixed-shape snapshot for vanilla entity tracking. Never saved to disk. */
public final class BirdTelemetry {
    public static final int FOLLOW = 1;
    public static final int RECALL = 2;
    public static final int REMOTE = 4;
    public static final int OBSERVATION = 8;
    public static final int TRACKING = 16;
    public static final int TARGET_VISIBLE = 32;
    public static final int RECOVERY = 64;
    public static final int HAS_NAVIGATION_TARGET = 128;
    public static final int WAITING_FOR_OWNER = 256;
    public static final int ENERGY_RESERVE = 512;

    private BirdTelemetry() {}

    public static CompoundTag snapshot(ReconBirdEntity bird) {
        var modules = bird.getBirdModules();
        var patrol = modules.require("patrol_return", PatrolReturnModule.class);
        var navigation = modules.require("navigation", NavigationModule.class);
        CompoundTag tag = new CompoundTag();
        int flags = 0;
        if (modules.require("owner_follow", OwnerFollowModule.class).enabled()) flags |= FOLLOW;
        if (modules.require("owner_recall", OwnerRecallModule.class).active()) flags |= RECALL;
        if (RemoteFlightController.active(bird)) flags |= REMOTE;
        if (bird.observation().active()) flags |= OBSERVATION;
        if (bird.targetTracker().active()) flags |= TRACKING;
        if (bird.targetTracker().targetVisible()) flags |= TARGET_VISIBLE;
        if (navigation.isStalled() || patrol.recovering()) flags |= RECOVERY;
        if (navigation.hasTarget()) flags |= HAS_NAVIGATION_TARGET;
        if (patrol.waitingForOwner() || bird.waitingForOwner()) flags |= WAITING_FOR_OWNER;
        var energy=modules.require("energy",dev.arglasses.reconbird.module.power.EnergyModule.class);
        if (energy.low()) flags |= ENERGY_RESERVE;
        tag.putInt("Flags", flags);
        tag.putInt("Energy",energy.percent());
        var orbit = modules.require("orbit", dev.arglasses.reconbird.module.navigation.OrbitModule.class);
        tag.putString("Task", orbit.holding() ? "SAFE_HOLD" : switch (orbit.mode()) {
            case PLAYER -> "ORBIT_PLAYER";
            case FIXED -> "ORBIT_FIXED";
            case OFF -> patrol.mode().name();
        });
        var autonomy = dev.arglasses.reconbird.module.navigation.BirdCommandService.autonomy(bird);
        var prefs = autonomy.settings();
        tag.putInt("Behavior", prefs.idle().ordinal());
        tag.putInt("Completed", prefs.completed().ordinal());
        tag.putBoolean("ReturnOnLoss", prefs.returnOnLoss());
        tag.putInt("Distance", prefs.distance());
        tag.putInt("Radius", prefs.radius());
        tag.putInt("Altitude", prefs.height());
        tag.putBoolean("Identify", prefs.identify());
        tag.putString("Activity", activity(flags, patrol, orbit, autonomy.holding()));
        tag.putInt("Index", patrol.waypointIndex());
        tag.putInt("Count", patrol.waypointCount());
        var waypoint = patrol.currentWaypoint();
        if (waypoint == null) waypoint = navigation.target();
        if (waypoint != null) {
            tag.putDouble("X", waypoint.x);
            tag.putDouble("Y", waypoint.y);
            tag.putDouble("Z", waypoint.z);
        }
        return tag;
    }

    private static String activity(int flags, PatrolReturnModule patrol,
            dev.arglasses.reconbird.module.navigation.OrbitModule orbit, boolean hold) {
        if ((flags & WAITING_FOR_OWNER) != 0) return "disconnected";
        if ((flags & REMOTE) != 0) return "manual";
        if ((flags & RECOVERY) != 0) return "replanning";
        if ((flags & RECALL) != 0 || patrol.mode() == PatrolReturnModule.Mode.RETURNING) return "returning";
        if ((flags & TRACKING) != 0) return "tracking";
        if (patrol.mode() == PatrolReturnModule.Mode.PATROL || (flags & HAS_NAVIGATION_TARGET) != 0
                && orbit.mode() == dev.arglasses.reconbird.module.navigation.OrbitModule.Mode.OFF
                && (flags & FOLLOW) == 0) return "mission";
        if (hold || orbit.holding() || patrol.mode() == PatrolReturnModule.Mode.PAUSED) return "holding";
        if ((flags & FOLLOW) != 0 || orbit.trackingOwner()) return "following";
        if (orbit.mode() != dev.arglasses.reconbird.module.navigation.OrbitModule.Mode.OFF) return "patrolling";
        return "holding";
    }
}
