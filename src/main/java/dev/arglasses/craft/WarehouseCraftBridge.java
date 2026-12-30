package dev.arglasses.craft;

import dev.arglasses.warehouse.WarehouseService;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

/** 合成规划只读取在线库存，材料和合成格一起进入库存写入日志。 */
final class WarehouseCraftBridge {
    private WarehouseCraftBridge() {}

    static WarehouseService.CraftMaterials materials(ServerPlayer player,List<CraftInventory.Position> pattern,String network) {
        return WarehouseService.findCraftMaterials(player,pattern.stream().map(CraftInventory.Position::ingredient).toList(), network);
    }
}
