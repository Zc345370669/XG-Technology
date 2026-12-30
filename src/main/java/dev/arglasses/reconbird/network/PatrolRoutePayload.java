package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.ArrayList;
import java.util.List;

/** Client-proposed patrol route; every coordinate is bounded and authorized on the server. */
public record PatrolRoutePayload(BirdRequest request, List<Vec3> waypoints, boolean repeat) implements CustomPacketPayload {
    public static final Type<PatrolRoutePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "patrol_route"));
    public PatrolRoutePayload(BirdRequest request, List<Vec3> waypoints) {
        this(request, waypoints, true);
    }

    public static final Type<PatrolRoutePayload> ONCE = new Type<>(ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "patrol_once"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PatrolRoutePayload> STREAM_CODEC = codec(true);
    public static final StreamCodec<RegistryFriendlyByteBuf, PatrolRoutePayload> ONCE_CODEC = codec(false);

    private static StreamCodec<RegistryFriendlyByteBuf, PatrolRoutePayload> codec(boolean repeat) {
        return StreamCodec.of(
            (buf, msg) -> {
                if (msg.waypoints() == null || msg.waypoints().isEmpty() || msg.waypoints().size() > 16)
                    throw new IllegalArgumentException("Invalid outgoing waypoint count");
                msg.request().write(buf);
                buf.writeVarInt(msg.waypoints().size());
                for (Vec3 v : msg.waypoints()) { buf.writeDouble(v.x); buf.writeDouble(v.y); buf.writeDouble(v.z); }
            },
            buf -> {
                BirdRequest request = BirdRequest.read(buf);
                int count = buf.readVarInt();
                if (count < 1 || count > 16) throw new IllegalArgumentException("Invalid waypoint count");
                List<Vec3> points = new ArrayList<>(count);
                for (int i = 0; i < count; i++) points.add(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
                return new PatrolRoutePayload(request, List.copyOf(points), repeat);
            });
    }
    @Override public Type<? extends CustomPacketPayload> type() { return repeat ? TYPE : ONCE; }
    public static void handle(PatrolRoutePayload msg, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer player)) return;
        if (msg.waypoints().isEmpty() || msg.waypoints().size() > 16) return;
        for (Vec3 v : msg.waypoints()) {
            if (!Double.isFinite(v.x) || !Double.isFinite(v.y) || !Double.isFinite(v.z)) return;
            if (v.distanceToSqr(player.position()) > 96 * 96) return;
            if (v.y <= player.level().getMinBuildHeight() || v.y >= player.level().getMaxBuildHeight()) return;
        }
        ReconBirdEntity bird = msg.request().resolve(player);
        if (bird != null) BirdCommandService.patrol(player, bird, msg.waypoints(), msg.repeat());
    }
}
