package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 单一地图航点。沿用 UUID、所有权、限频和维度校验。 */
public record NavigatePayload(BirdRequest request, Vec3 destination) implements CustomPacketPayload {
    public static final Type<NavigatePayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("arglasses","map_navigate"));
    public static final StreamCodec<RegistryFriendlyByteBuf,NavigatePayload> STREAM_CODEC=StreamCodec.of(
            (buffer,msg)->{
                msg.request.write(buffer);
                buffer.writeDouble(msg.destination.x);buffer.writeDouble(msg.destination.y);buffer.writeDouble(msg.destination.z);
            }, buffer->new NavigatePayload(BirdRequest.read(buffer),new Vec3(buffer.readDouble(),buffer.readDouble(),buffer.readDouble())));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(NavigatePayload msg,IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer player)) return;
        var bird=msg.request.resolve(player);
        if (bird==null) return;
        boolean accepted=BirdCommandService.navigateMap(player,bird,msg.destination);
        player.displayClientMessage(Component.translatable(accepted?"map.arglasses.accepted":"map.arglasses.inaccessible"),true);
    }
}
