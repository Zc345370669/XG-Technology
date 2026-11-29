package dev.arglasses;

import dev.arglasses.core.device.DeviceIdentity;
import dev.arglasses.core.network.CoreNetwork;
import dev.arglasses.migration.LegacyRegistryAliases;
import dev.arglasses.reconbird.registry.BirdEntities;
import dev.arglasses.reconbird.registry.BirdItems;
import dev.arglasses.integration.connection.CameraSessions;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.EquipmentTransactions;
import dev.arglasses.storage.Storage;
import dev.arglasses.upgrade.Upgrades;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 统一 NeoForge 入口。集中注册共享数据、设备和网络，客户端订阅器通过 Dist.CLIENT 独立加载。
 * 新增设备时在其功能包声明注册项，在此绑定事件总线。
 */
@Mod(ARGlasses.ID)
public final class ARGlassesMod {
    public ARGlassesMod(IEventBus modBus, net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,
                dev.arglasses.core.config.ReconFlightConfig.SPEC, "arglasses-flight.toml");
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT,
                dev.arglasses.core.config.FusionConfig.CLIENT);
        LegacyRegistryAliases.register();
        BirdEntities.ENTITIES.register(modBus);
        BirdItems.ITEMS.register(modBus);
        DeviceIdentity.COMPONENTS.register(modBus);
        dev.arglasses.core.recipe.WorkbenchRecipe.SERIALIZERS.register(modBus);
        NeoForge.EVENT_BUS.addListener(dev.arglasses.core.recipe.RecipeConflicts::sync);
        CameraSessions.register();
        Equipment.ITEMS.register(modBus);
        dev.arglasses.equipment.GlassesNames.COMPONENTS.register(modBus);
        Equipment.ATTACHMENTS.register(modBus);
        Upgrades.COMPONENTS.register(modBus);
        Storage.ATTACHMENTS.register(modBus);
        dev.arglasses.storage.BackpackMenu.MENUS.register(modBus);
        modBus.addListener(CoreNetwork::register);
        modBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, dev.arglasses.equipment.TechnologyTab::register);
        modBus.addListener(dev.arglasses.equipment.TechnologyTab::contents);
        NeoForge.EVENT_BUS.addListener(Equipment::prepareDrop);
        NeoForge.EVENT_BUS.addListener(DeviceIdentity::prepareDrop);
        NeoForge.EVENT_BUS.addListener(Equipment::preparePlayer);
        NeoForge.EVENT_BUS.addListener(EquipmentTransactions::login);
        NeoForge.EVENT_BUS.addListener(EquipmentTransactions::logout);
        NeoForge.EVENT_BUS.addListener(EquipmentTransactions::respawn);
        NeoForge.EVENT_BUS.addListener(dev.arglasses.storage.BackpackWatch::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, Equipment::onDeathDrops);
    }
}
