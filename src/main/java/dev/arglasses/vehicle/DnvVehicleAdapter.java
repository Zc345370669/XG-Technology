package dev.arglasses.vehicle;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

/** 对已核对的 DNV 底盘使用只读同步数据。专有能源、瞄准和告警由宿主绘制。 */
final class DnvVehicleAdapter implements VehicleAdapters.Adapter {
    @Override public boolean matches(ResourceLocation id,Entity entity) {
        String ns=id.getNamespace();
        return ns.equals("doggiesnewvehicle") || ns.equals("doggievehicle") || ns.equals("libertad")
                || ns.equals("dnvcarriercube");
    }
    @Override public VehicleReading read(LocalPlayer player,Entity entity) {
        var mod=ModList.get().getModContainerById("doggiesnewvehicle");
        if (mod.isEmpty()) return null;
        String version = mod.get().getModInfo().getVersion().toString();
        String implementation = entity.getClass().getName();
        if (version.equals("1.1.64-sbw0.8.9.1")) {
            return switch (implementation) {
                case "com.liucodex.doggiesnewvehicle.armored.DnvApocalypseEntity",
                     "com.liucodex.doggiesnewvehicle.armored.DnvProject612Entity",
                     "com.liucodex.doggiesnewvehicle.armored.DnvBlizzardEntity" ->
                        SuperbVehicleAdapter.readVehicle(player, entity, false);
                default -> null;
            };
        }
        if (!version.equals("1.20") || !implementation.startsWith("com.liucodex.")) return null;
        // DNV 独立原生叠层的射控语义不同。本适配只使用双方共有的、可验证的座位与底盘同步值。
        String type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
        boolean baseStrip=type.equals("apocalypse") || type.equals("project612");
        return SuperbVehicleAdapter.readVehicle(player,entity,baseStrip);
    }
}
