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
        if (patrol.waitingForOwner()) flags |= WAITING_FOR_OWNER;
        tag.putInt("Flags", flags);
        tag.putInt("Energy",modules.require("energy",dev.arglasses.reconbird.module.power.EnergyModule.class).percent());
        var orbit = modules.require("orbit", dev.arglasses.reconbird.module.navigation.OrbitModule.class);
        tag.putString("Task", orbit.holding() ? "SAFE_HOLD" : switch (orbit.mode()) {
            case PLAYER -> "ORBIT_PLAYER";
            case FIXED -> "ORBIT_FIXED";
            case OFF -> patrol.mode().name();
        });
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
}
