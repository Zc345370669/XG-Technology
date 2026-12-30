package dev.arglasses.warehouse;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

/** 原版容器身份由区块实体持久 UUID、实际双箱拓扑及库存接口共同限定。 */
final class ContainerIdentity {
    private static final String TAG = "xg_storage_identity";
    record View(BlockPos anchor, BlockPos partner, BlockEntity first, BlockEntity second, Container container,
                net.neoforged.neoforge.items.IItemHandler handler, String shape) {
        boolean usable(net.minecraft.server.level.ServerPlayer player) {
            return accessible(first,player) && (second==null || accessible(second,player));
        }

        private static boolean accessible(BlockEntity entity,net.minecraft.server.level.ServerPlayer player) {
            if (entity instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity loot
                    && loot.getLootTable()!=null) return false;
            return !(entity instanceof net.minecraft.world.level.block.entity.BaseContainerBlockEntity storage) || storage.canOpen(player);
        }

        String fingerprint(boolean assign) {
            UUID firstId = stamp(first, assign);
            UUID secondId = second == null ? null : stamp(second, assign);
            if (firstId == null || second != null && secondId == null) return "";
            return shape + "|" + firstId + "|" + (secondId == null ? "" : partner.asLong() + "|" + secondId);
        }
    }
    private ContainerIdentity() {}

    static View view(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return null;
        var state = level.getBlockState(pos);
        var entity = level.getBlockEntity(pos);
        if (entity == null || entity.isRemoved()) return null;
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (state.getBlock() instanceof ChestBlock chest && entity instanceof ChestBlockEntity) {
            BlockPos anchor = pos, partner = null;
            BlockEntity first = entity, second = null;
            if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                partner = pos.relative(ChestBlock.getConnectedDirection(state));
                if (!level.isLoaded(partner)) return null;
                var other = level.getBlockState(partner);
                var otherEntity = level.getBlockEntity(partner);
                if (other.getBlock() != chest || !(otherEntity instanceof ChestBlockEntity)
                        || other.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                        || !partner.relative(ChestBlock.getConnectedDirection(other)).equals(pos)) return null;
                second = otherEntity;
                if (Long.compare(pos.asLong(), partner.asLong()) > 0) {
                    anchor = partner; partner = pos; first = second; second = entity;
                }
            }
            var inventory = ChestBlock.getContainer(chest, state, level, pos, true);
            if (inventory == null || !vanillaBlock(block)) return null;
            return new View(anchor, partner, first, second, inventory, null, block + ":" + inventory.getContainerSize());
        }
        if (entity instanceof BarrelBlockEntity barrel && vanillaBlock(block))
            return new View(pos, null, entity, null, barrel, null, block + ":" + barrel.getContainerSize());
        var capability = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, null);
        if (capability == null) return null;
        return new View(pos, null, entity, null, null, capability,
                block + ":" + capability.getClass().getName() + ":" + capability.getSlots());
    }

    private static boolean vanillaBlock(String id) { return id.startsWith("minecraft:"); }

    private static UUID stamp(BlockEntity entity, boolean assign) {
        var data = entity.getPersistentData();
        if (data.hasUUID(TAG)) return data.getUUID(TAG);
        if (!assign) return null;
        var id = UUID.randomUUID();
        data.putUUID(TAG, id);
        entity.setChanged();
        return id;
    }
}
