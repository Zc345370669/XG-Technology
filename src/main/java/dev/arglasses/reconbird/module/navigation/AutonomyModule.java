package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.power.EnergyModule;
import net.minecraft.nbt.CompoundTag;

/** 无明确任务时选择现有盘旋、返航或安全等待模块。 */
public final class AutonomyModule implements BirdModule {
    public enum Behavior { FOLLOW, PATROL, RETURN, HOLD }
    public record Settings(Behavior idle, Behavior completed, boolean returnOnLoss,
                           int distance, int radius, int height, boolean identify) {
        public static final Settings DEFAULT = new Settings(Behavior.FOLLOW, Behavior.FOLLOW, false, 9, 14, 12, true);
        public boolean valid() {
            return idle != null && completed != null && distance >= 5 && distance <= 24
                    && radius >= 8 && radius <= 32 && height >= 4 && height <= 24;
        }
    }

    private Settings settings = Settings.DEFAULT;
    private boolean explicitHold, afterRoute, loss;
    private int retry;

    @Override public String id() { return "autonomy"; }
    public Settings settings() { return settings; }
    public boolean holding() { return explicitHold; }
    public void clearHold() { explicitHold = afterRoute = false; retry = 0; }
    public void returned() { explicitHold = true; }
    public void routeCompleted() { afterRoute = true; explicitHold = false; retry = 0; }

    public void configure(ReconBirdEntity bird, Settings next) {
        if (!next.valid() || next.equals(settings)) return;
        settings = next;
        var orbit = bird.getBirdModules().require("orbit", OrbitModule.class);
        if (orbit.personal()) orbit.stop(bird);
        clearHold();
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        var modules = bird.getBirdModules();
        var owner = BirdCommandService.loadedOwner(bird);
        boolean available = BirdCommandService.availableOwner(owner, bird);
        var orbit = modules.require("orbit", OrbitModule.class);
        if (!available || owner.distanceToSqr(bird) > dev.arglasses.core.smart.PlayerTech.communicationsSquared(owner)) {
            if (!loss && orbit.personal()) orbit.stop(bird);
            loss = true;
            // 航线、跟踪及主动待命优先于空闲失联策略。无主人的运行世界只执行安全等待。
            if (available && settings.returnOnLoss() && idle(bird) && retry-- <= 0) {
                retry = 60;
                modules.require("patrol_return", PatrolReturnModule.class).returnHome(bird);
            }
            return;
        }
        if (loss) {
            loss = false;
            retry = 0;
        }
        if (!idle(bird)) return;
        var flight = modules.require("flight", FlightModule.class).state();
        if (flight == FlightState.PERCHED || flight == FlightState.LANDING
                || modules.require("energy", EnergyModule.class).low() || retry-- > 0) return;
        retry = 30;
        switch (afterRoute ? settings.completed() : settings.idle()) {
            case FOLLOW -> orbit.startSmart(bird, owner.position());
            case PATROL -> orbit.startAutonomousPatrol(bird, owner.position());
            case RETURN -> {
                if (!modules.require("patrol_return", PatrolReturnModule.class).returnHome(bird)) returned();
            }
            case HOLD -> returned();
        }
    }

    private boolean idle(ReconBirdEntity bird) {
        var modules = bird.getBirdModules();
        return !explicitHold && !bird.targetTracker().active()
                && !modules.require("navigation", NavigationModule.class).hasTarget()
                && !modules.require("owner_follow", OwnerFollowModule.class).enabled()
                && !modules.require("owner_recall", OwnerRecallModule.class).active()
                && modules.require("orbit", OrbitModule.class).mode() == OrbitModule.Mode.OFF
                && modules.require("patrol_return", PatrolReturnModule.class).mode() == PatrolReturnModule.Mode.IDLE;
    }

    @Override public void save(CompoundTag tag) {
        tag.putString("Idle", settings.idle().name());
        tag.putString("Completed", settings.completed().name());
        tag.putBoolean("ReturnOnLoss", settings.returnOnLoss());
        tag.putInt("Distance", settings.distance());
        tag.putInt("Radius", settings.radius());
        tag.putInt("Height", settings.height());
        tag.putBoolean("Identify", settings.identify());
        tag.putBoolean("Hold", explicitHold);
        tag.putBoolean("AfterRoute", afterRoute);
    }

    @Override public void load(CompoundTag tag) {
        var loaded = new Settings(behavior(tag.getString("Idle")), behavior(tag.getString("Completed")),
                tag.getBoolean("ReturnOnLoss"), tag.getInt("Distance"), tag.getInt("Radius"), tag.getInt("Height"),
                !tag.contains("Identify") || tag.getBoolean("Identify"));
        settings = loaded.valid() ? loaded : Settings.DEFAULT;
        explicitHold = tag.getBoolean("Hold");
        afterRoute = tag.getBoolean("AfterRoute");
        loss = false;
        retry = 0;
    }

    private static Behavior behavior(String value) {
        for (var behavior : Behavior.values()) if (behavior.name().equals(value)) return behavior;
        return Behavior.FOLLOW;
    }
}
