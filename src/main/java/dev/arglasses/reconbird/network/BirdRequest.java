package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/** Fixed-size identity and ordering header shared by all control requests. */
public record BirdRequest(int entityId, UUID birdId, long sequence) {
    private static final int REQUESTS_PER_SECOND = 64;
    private static final int BURST_PER_TICK = 12;
    // All access is on the server game thread. The value does not retain the connection.
    private static final WeakHashMap<ServerGamePacketListenerImpl, Window> REQUESTS = new WeakHashMap<>();
    private static final class Window {
        long sequence;
        int windowStart;
        int tick;
        int inWindow;
        int inTick;
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(entityId);
        buffer.writeUUID(birdId);
        buffer.writeVarLong(sequence);
    }

    public static BirdRequest read(RegistryFriendlyByteBuf buffer) {
        return new BirdRequest(buffer.readVarInt(), buffer.readUUID(), buffer.readVarLong());
    }

    public ReconBirdEntity resolve(ServerPlayer player) {
        if (!BirdCommandService.online(player)
                || !(player.level().getEntity(entityId) instanceof ReconBirdEntity bird)
                || !bird.getUUID().equals(birdId) || !BirdCommandService.controlAuthorized(player, bird)) return null;
        var connection = player.connection;
        if (connection == null) return null;
        Window window = REQUESTS.computeIfAbsent(connection, key -> new Window());
        int tick = player.getServer().getTickCount();
        if (tick < window.windowStart || tick - window.windowStart >= 20) {
            window.windowStart = tick;
            window.inWindow = 0;
        }
        if (tick != window.tick) {
            window.tick = tick;
            window.inTick = 0;
        }
        if (!isNewer(sequence, window.sequence) || window.inWindow >= REQUESTS_PER_SECOND
                || window.inTick >= BURST_PER_TICK) return null;
        window.inWindow++;
        window.inTick++;
        window.sequence = sequence;
        return bird;
    }

    static void forget(ServerGamePacketListenerImpl connection) {
        REQUESTS.remove(connection);
    }

    static void clear() {
        REQUESTS.clear();
    }

    public static boolean isNewer(long sequence, long previous) {
        return sequence > 0 && sequence > previous;
    }
}
