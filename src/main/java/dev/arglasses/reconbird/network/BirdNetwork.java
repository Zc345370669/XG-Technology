package dev.arglasses.reconbird.network;

import dev.arglasses.reconbird.ARReconBird;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = ARReconBird.MOD_ID)
public final class BirdNetwork {
    private BirdNetwork() {}
    @SubscribeEvent public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) BirdRequest.forget(player.connection);
    }

    @SubscribeEvent public static void serverStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        BirdRequest.clear();
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.optional().playToServer(AutonomySettingsPayload.TYPE, AutonomySettingsPayload.CODEC, AutonomySettingsPayload::handle);
        registrar.optional().playToServer(PatrolRoutePayload.ONCE, PatrolRoutePayload.ONCE_CODEC, PatrolRoutePayload::handle);
        registrar.playToServer(ObservationPayload.TYPE, ObservationPayload.STREAM_CODEC, ObservationPayload::handle);
        registrar.playToServer(RemoteControlPayload.TYPE, RemoteControlPayload.STREAM_CODEC, RemoteControlPayload::handle);
        registrar.playToServer(TargetFollowPayload.TYPE, TargetFollowPayload.STREAM_CODEC, TargetFollowPayload::handle);
        registrar.playToServer(WheelCommandPayload.TYPE, WheelCommandPayload.STREAM_CODEC, WheelCommandPayload::handle);
        registrar.playToServer(NavigatePayload.TYPE,NavigatePayload.STREAM_CODEC,NavigatePayload::handle);
        registrar.playToServer(PatrolRoutePayload.TYPE, PatrolRoutePayload.STREAM_CODEC, PatrolRoutePayload::handle);
    }
}
