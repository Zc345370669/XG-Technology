package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.network.BirdRequest;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.Entity;

final class ClientBirdRequests {
    private static ClientPacketListener connection;
    private static long sequence;

    private ClientBirdRequests() {}

    static BirdRequest next(Entity bird) {
        return next(bird.getId(), bird.getUUID());
    }

    static BirdRequest next(int id, UUID uuid) {
        var current = Minecraft.getInstance().getConnection();
        if (current != connection) {
            clear();
            connection = current;
        }
        return new BirdRequest(id, uuid, ++sequence);
    }

    static void clear() {
        connection = null;
        sequence = 0;
    }
}
