package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.control.RemoteFlightController;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端仅提交控制意图；服务端重新检查主人、距离和实体状态。 */
public record RemoteControlPayload(BirdRequest request, byte forward, byte turn, byte vertical, float yaw, float pitch, boolean active, boolean boost, boolean brake)
        implements CustomPacketPayload {
    public static final Type<RemoteControlPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ARReconBird.MOD_ID, "remote_flight_cp5"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RemoteControlPayload> STREAM_CODEC = StreamCodec.of(
            (buf, msg) -> { msg.request().write(buf); buf.writeByte(msg.forward); buf.writeByte(msg.turn);
                buf.writeByte(msg.vertical); buf.writeFloat(msg.yaw); buf.writeFloat(msg.pitch); buf.writeBoolean(msg.active); buf.writeBoolean(msg.boost); buf.writeBoolean(msg.brake); },
            buf -> new RemoteControlPayload(BirdRequest.read(buf), buf.readByte(), buf.readByte(), buf.readByte(), buf.readFloat(), buf.readFloat(), buf.readBoolean(),buf.readBoolean(),buf.readBoolean()));

    /** 保留旧调用签名。turn 槽现在是横向轴，正值表示视角右侧。 */
    public RemoteControlPayload(BirdRequest request,byte forward,byte turn,byte vertical,float yaw,float pitch,boolean active){
        this(request,forward,turn,vertical,yaw,pitch,active,false,false);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public boolean validInput() {
        return Math.abs(forward) <= 1 && Math.abs(turn) <= 1 && Math.abs(vertical) <= 1
                && Float.isFinite(yaw) && Math.abs(yaw) <= 36000
                && Float.isFinite(pitch) && Math.abs(pitch) <= 90;
    }

    public static void handle(RemoteControlPayload message, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        if (message.active() && !message.validInput()) return;
        ReconBirdEntity bird = message.request().resolve(player);
        if (bird == null || (message.active() && !bird.observation().isViewing(player, bird))) return;
        RemoteFlightController.accept(player, bird, message);
    }
}
