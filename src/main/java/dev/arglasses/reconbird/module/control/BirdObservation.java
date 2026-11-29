package dev.arglasses.reconbird.module.control;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.server.level.ServerPlayer;

public final class BirdObservation {
    private static final int LEASE_TICKS = 50;
    private java.lang.ref.WeakReference<ServerPlayer> viewer;
    private long lastTick;

    public boolean active() { return viewer != null; }

    public boolean isViewing(ServerPlayer player, ReconBirdEntity bird) {
        long elapsed = bird.level().getGameTime() - lastTick;
        return viewer != null && viewer.get() == player && elapsed >= 0 && elapsed <= LEASE_TICKS;
    }

    public void update(ServerPlayer player, ReconBirdEntity bird, boolean viewing) {
        if (!viewing) {
            clear(bird);
            return;
        }
        if (viewer == null || viewer.get() != player) {
            clear(bird);
            viewer = new java.lang.ref.WeakReference<>(player);
        }
        lastTick = bird.level().getGameTime();
    }

    public void tick(ReconBirdEntity bird) {
        if (viewer == null) return;
        long elapsed = bird.level().getGameTime() - lastTick;
        if (elapsed < 0 || elapsed > LEASE_TICKS || !BirdCommandService.authorized(viewer.get(), bird)) clear(bird);
    }

    public void clear(ReconBirdEntity bird) {
        if (viewer == null) return;
        viewer = null;
        RemoteFlightController.stop(bird);
        AutoTargetTracker.stop(bird);
    }
}
