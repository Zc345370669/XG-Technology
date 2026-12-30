package dev.arglasses.core.network;

import dev.arglasses.integration.connection.CameraSessions;
import dev.arglasses.network.Requests;
import dev.arglasses.reconbird.network.BirdNetwork;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 统一协议版本。各模块声明自己的消息及校验，共用 NeoForge 主线程处理器。 */
public final class CoreNetwork {
    private CoreNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("fusion-12");
        Requests.register(registrar);
        dev.arglasses.arsenal.ArsenalNetwork.register(registrar);
        dev.arglasses.scan.PulseNetwork.register(registrar);
        BirdNetwork.register(registrar);
        CameraSessions.registerPayloads(registrar);
        dev.arglasses.core.smart.PlayerTech.register(registrar);
        dev.arglasses.storage.SmartInventory.register(registrar);
        dev.arglasses.storage.Favorites.register(registrar);
        dev.arglasses.craft.HoloCraftNetwork.register(registrar);
        dev.arglasses.warehouse.WarehouseNetwork.register(registrar);
        dev.arglasses.core.smart.MapPrivacy.register(registrar);
        dev.arglasses.integration.connection.CameraContacts.register(registrar);
    }
}
