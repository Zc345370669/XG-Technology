package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Only explicit, server-authorized commands. Unsupported sectors are not transmitted. */
public record WheelCommandPayload(BirdRequest request, byte command) implements CustomPacketPayload {
    public static final byte FOLLOW = 0, HOVER = 1, PATROL = 2, RECALL = 5, ORBIT = 6, ORBIT_FIXED = 7, RECOVER = 8, RETURN_HOME = 9;
    public static final Type<WheelCommandPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "wheel_command"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WheelCommandPayload> STREAM_CODEC = StreamCodec.of(
            (buf, value) -> { value.request().write(buf); buf.writeByte(value.command()); },
            buf -> new WheelCommandPayload(BirdRequest.read(buf), buf.readByte()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(WheelCommandPayload value, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        byte command = value.command();
        if (command < FOLLOW || command > RETURN_HOME || command == 3 || command == 4) return;
        ReconBirdEntity bird = value.request().resolve(player);
        if (bird == null) return;
        switch (value.command()) {
            case FOLLOW -> BirdCommandService.follow(player, bird, true);
            case HOVER -> BirdCommandService.hover(player, bird);
            case PATROL -> {
                // Four bounded waypoints around the owner's current position.
                // No arbitrary client-provided coordinates are trusted.
                var center = player.position();
                double radius = 14.0;
                double height = Math.max(bird.getY(), player.getY() + 12.0);
                java.util.List<net.minecraft.world.phys.Vec3> route = java.util.List.of(
                        new net.minecraft.world.phys.Vec3(center.x + radius, height, center.z),
                        new net.minecraft.world.phys.Vec3(center.x, height, center.z + radius),
                        new net.minecraft.world.phys.Vec3(center.x - radius, height, center.z),
                        new net.minecraft.world.phys.Vec3(center.x, height, center.z - radius));
                BirdCommandService.patrol(player, bird, route);
            }
            case RECALL -> BirdCommandService.recall(player, bird);
            case ORBIT -> BirdCommandService.orbit(player, bird, false);
            case ORBIT_FIXED -> BirdCommandService.orbit(player, bird, true);
            case RECOVER -> bird.recoverTo(player);
            case RETURN_HOME -> BirdCommandService.returnHome(player, bird);
            default -> { /* Reject unknown/unsupported commands */ }
        }
    }
}
