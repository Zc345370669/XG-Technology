package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.control.AutoTargetTracker;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

/** 客户端仅请求跟踪；服务端独立核验目标、主人及视线。 */
public record TargetFollowPayload(BirdRequest request, UUID targetId, boolean enabled) implements CustomPacketPayload {
    public static final Type<TargetFollowPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "target_follow"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TargetFollowPayload> STREAM_CODEC = StreamCodec.of(
            (buf, msg) -> { msg.request().write(buf); buf.writeUUID(msg.targetId()); buf.writeBoolean(msg.enabled()); },
            buf -> new TargetFollowPayload(BirdRequest.read(buf), buf.readUUID(), buf.readBoolean()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(TargetFollowPayload msg, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        ReconBirdEntity bird = msg.request().resolve(player);
        if (bird == null || (msg.enabled() && !bird.observation().isViewing(player, bird))) return;
        AutoTargetTracker.request(player, bird, msg.targetId(), msg.enabled());
    }
}
