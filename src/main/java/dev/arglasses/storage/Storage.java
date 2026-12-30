package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.core.smart.PlayerTech;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameRules;
import java.util.Collection;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class Storage {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ARGlasses.ID);
    private static final Supplier<AttachmentType<ItemStackHandler>> CONTENTS = ATTACHMENTS.register("storage",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag, ItemStackHandler>serializable(ExtensionItems::new).copyOnDeath().build());

    private Storage() {}

    private static final class ExtensionItems extends ItemStackHandler {
        private long revision;
        private long occupiedRevision=-1;
        private int occupied;
        ExtensionItems() { super(StorageCapacity.BACKPACK_EXTRA); }

        @Override protected void onContentsChanged(int slot) {revision++;}
        private int occupied() {
            if(occupiedRevision==revision) return occupied;
            occupiedRevision=revision;
            occupied=0;
            for(int i=getSlots()-1;i>=0;i--) if(!getStackInSlot(i).isEmpty()) {
                occupied=i+1;
                break;
            }
            return occupied;
        }

        @Override public void deserializeNBT(net.minecraft.core.HolderLookup.Provider registries,
                                              net.minecraft.nbt.CompoundTag data) {
            net.minecraft.nbt.CompoundTag normalized = data.copy();
            // 阶段 35 合法数据最多 45 格。新的固定后备面积既容纳旧格，也容纳配置降低后暂不可写的格。
            normalized.putInt("Size", Math.max(StorageCapacity.BACKPACK_EXTRA,data.getInt("Size")));
            super.deserializeNBT(registries, normalized);
            revision++;
            // 附件载入时只转换实际保存的旧款，保留槽位置与内容数量。
            for (int index = 0; index < getSlots(); index++) {
                ItemStack old = getStackInSlot(index);
                ItemStack replacement = Equipment.migrateLegacy(old);
                if (replacement != old) setStackInSlot(index, replacement);
            }
        }
    }

    static ItemStackHandler contents(ServerPlayer player) { return player.getData(CONTENTS); }
    private static ExtensionItems extension(ServerPlayer player) {return (ExtensionItems)contents(player);}
    static long revision(ServerPlayer player) {return extension(player).revision;}
    static void changed(ServerPlayer player) {extension(player).revision++;}

    public static int backingSlots() { return StorageCapacity.BACKPACK_EXTRA; }

    /** 缩容仅拦截即将移除的已用格，历史保留格仍可提取。 */
    public static boolean canReduce(ServerPlayer player, int before, int after) {
        if (after >= before) return true;
        var items = contents(player);
        for (int slot = after; slot < before; slot++) if (!items.getStackInSlot(slot).isEmpty()) return false;
        return true;
    }

    public static int accessible(ServerPlayer player) {
        return canOpen(player)?PlayerTech.extra(player):0;
    }

    static boolean canOpen(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator()  && Equipment.canEquip(Equipment.worn(player));
    }

    static int visibleSlots(ServerPlayer player) {
        if(!canOpen(player)) return 0;
        return Math.max(accessible(player),Math.min(StorageCapacity.MENU_LIMIT,extension(player).occupied()));
    }

    public static void appendDeathDrops(ServerPlayer player,Collection<ItemEntity> drops) {
        if(player.isSpectator()
                || !player.hasData(CONTENTS) || player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        var inventory=contents(player);
        for(int slot=0;slot<inventory.getSlots();slot++) {
            var stack=inventory.getStackInSlot(slot);
            if(stack.isEmpty()) continue;
            var drop=new ItemEntity(player.level(),player.getX(),player.getY()+.25,player.getZ(),stack.copy());
            drop.setDefaultPickUpDelay();
            drops.add(drop);
            inventory.setStackInSlot(slot,ItemStack.EMPTY);
        }
    }

    public static ItemStack insert(ServerPlayer player, int slot, ItemStack stack, boolean simulate) {
        return slot >= 0 && slot < accessible(player)
                ? player.getData(CONTENTS).insertItem(slot, stack.copy(), simulate) : stack;
    }

    public static ItemStack extract(ServerPlayer player, int slot, int amount, boolean simulate) {
        return canOpen(player) && slot >= 0 && slot < contents(player).getSlots() && amount > 0
                ? player.getData(CONTENTS).extractItem(slot, amount, simulate).copy() : ItemStack.EMPTY;
    }

}
