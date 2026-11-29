package dev.arglasses.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Optional client API. The bird mod owns authorization, real capture, texture lifetime, and synchronization. */
public final class ReconBirdLink {
    private static final CopyOnWriteArrayList<Provider> PROVIDERS = new CopyOnWriteArrayList<>();
    private ReconBirdLink() {}

    public enum LinkState { CONNECTING, STREAMING, LOST }
    public record Track(int entityId, Vec3 position, Vec3 velocity) {}
    public record Camera(Vec3 position, Vec3 forward, Vec3 up, Optional<ResourceLocation> liveTexture) {}
    public record Snapshot(ResourceKey<Level> dimension, long sampledTick, LinkState signal, Track bird,
                           Optional<Camera> camera, List<Track> targets, Optional<Track> projectile) {
        public Snapshot {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(signal);
            Objects.requireNonNull(bird);
            Objects.requireNonNull(camera);
            Objects.requireNonNull(projectile);
            targets = List.copyOf(targets);
            if (targets.size() > 32) throw new IllegalArgumentException("Too many tracks");
        }
    }
    @FunctionalInterface
    public interface Provider { Optional<Snapshot> activeFeed(Player viewer); }
    public static AutoCloseable register(Provider provider) {
        PROVIDERS.add(Objects.requireNonNull(provider));
        return () -> PROVIDERS.remove(provider);
    }

    public static Optional<Snapshot> activeFeed(Player viewer) {
        for (var provider : PROVIDERS) {
            try {
                var data = provider.activeFeed(viewer);
                if (data.isEmpty()) continue;
                var feed = data.get();
                long age = viewer.level().getGameTime() - feed.sampledTick;
                if (feed.dimension.equals(viewer.level().dimension()) && age >= 0 && age <= 20) return data;
            } catch (RuntimeException | LinkageError unavailable) {
                // Missing or outdated providers leave the view disconnected.
            }
        }
        return Optional.empty();
    }
}
