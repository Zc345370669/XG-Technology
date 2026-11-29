package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ObservationPayload(BirdRequest request, boolean viewing) implements CustomPacketPayload {
    public static final Type<ObservationPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "observation"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ObservationPayload> STREAM_CODEC = StreamCodec.of(
            (buf, message) -> { message.request.write(buf); buf.writeBoolean(message.viewing); },
            buf -> new ObservationPayload(BirdRequest.read(buf), buf.readBoolean()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void handle(ObservationPayload message, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        var bird = message.request.resolve(player);
        if (bird != null) bird.observation().update(player, bird, message.viewing);
    }
}
