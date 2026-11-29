package dev.arglasses.integration.targetsharing;

import dev.arglasses.ARGlasses;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 服务器确认的短期可见锁定目标，只发送给该设备的有效窗口观察者。 */
public record SharedTarget(UUID bird, UUID target) implements CustomPacketPayload {
    public static final int TTL_TICKS = 30;
    public static final Type<SharedTarget> TYPE = new Type<>(ARGlasses.id("camera_detection"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SharedTarget> CODEC = StreamCodec.of(
            (buf, payload) -> { buf.writeUUID(payload.bird); buf.writeUUID(payload.target); },
            buf -> new SharedTarget(buf.readUUID(), buf.readUUID()));

    @Override public Type<SharedTarget> type() { return TYPE; }
}
