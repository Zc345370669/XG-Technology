package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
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
        ExtensionItems() { super(StorageCapacity.BACKPACK_EXTRA); }

        @Override public void deserializeNBT(net.minecraft.core.HolderLookup.Provider registries,
                                              net.minecraft.nbt.CompoundTag data) {
            net.minecraft.nbt.CompoundTag normalized = data.copy();
            normalized.putInt("Size", StorageCapacity.BACKPACK_EXTRA);
            super.deserializeNBT(registries, normalized);
            // 附件载入时只转换实际保存的旧款，保留槽位置与内容数量。
            for (int index = 0; index < getSlots(); index++) {
                ItemStack old = getStackInSlot(index);
                ItemStack replacement = Equipment.migrateLegacy(old);
                if (replacement != old) setStackInSlot(index, replacement);
            }
        }
    }

    static ItemStackHandler contents(ServerPlayer player) { return player.getData(CONTENTS); }

    public static int accessible(ServerPlayer player) {
        ItemStack worn = Equipment.worn(player);
        return Equipment.kind(worn) == null ? 0 : StorageCapacity.BACKPACK_EXTRA;
    }

    public static ItemStack insert(ServerPlayer player, int slot, ItemStack stack, boolean simulate) {
        return slot >= 0 && slot < accessible(player)
                ? player.getData(CONTENTS).insertItem(slot, stack.copy(), simulate) : stack;
    }

    public static ItemStack extract(ServerPlayer player, int slot, int amount, boolean simulate) {
        return slot >= 0 && slot < accessible(player) && amount > 0
                ? player.getData(CONTENTS).extractItem(slot, amount, simulate).copy() : ItemStack.EMPTY;
    }

}
