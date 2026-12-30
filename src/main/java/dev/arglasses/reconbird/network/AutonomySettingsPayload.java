package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.module.navigation.AutonomyModule;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 自主偏好与机体绑定，由服务端执行常规设备、佩戴、距离和权限校验。 */
public record AutonomySettingsPayload(BirdRequest request, AutonomyModule.Settings settings) implements CustomPacketPayload {
    public static final Type<AutonomySettingsPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("arglasses", "bird_autonomy"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AutonomySettingsPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                value.request.write(buf);
                var s = value.settings;
                buf.writeEnum(s.idle());
                buf.writeEnum(s.completed());
                buf.writeBoolean(s.returnOnLoss());
                buf.writeByte(s.distance());
                buf.writeByte(s.radius());
                buf.writeByte(s.height());
                buf.writeBoolean(s.identify());
            }, buf -> new AutonomySettingsPayload(BirdRequest.read(buf), new AutonomyModule.Settings(
                    buf.readEnum(AutonomyModule.Behavior.class), buf.readEnum(AutonomyModule.Behavior.class),
                    buf.readBoolean(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte(),
                    buf.readBoolean())));

    @Override public Type<AutonomySettingsPayload> type() { return TYPE; }

    static void handle(AutonomySettingsPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !payload.settings.valid()) return;
        var bird = payload.request.resolve(player);
        if (bird == null || !BirdCommandService.controlAuthorized(player, bird)) return;
        BirdCommandService.autonomy(bird).configure(bird, payload.settings);
        player.displayClientMessage(Component.translatable("camera.arglasses.autonomy_saved"), true);
    }
}
