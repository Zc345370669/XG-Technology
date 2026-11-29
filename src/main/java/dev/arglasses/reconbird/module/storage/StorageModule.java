package dev.arglasses.reconbird.module.storage;

import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.core.OwnerIdentity;
import dev.arglasses.reconbird.registry.BirdItems;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** 每只机械鸟独立的 27 格物品容器。所有存取均由服务端菜单执行。 */
public final class StorageModule implements BirdModule, Container {
    public static final int SIZE = 27;
    private ReconBirdEntity bird;
    @Override public void onAttach(ReconBirdEntity entity) { bird = entity; }
    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    @Override public String id() { return "storage"; }
    @Override public int getContainerSize() { return SIZE; }
    @Override public boolean isEmpty() {
        for (ItemStack stack : items) if (!stack.isEmpty()) return false;
        return true;
    }
    @Override public ItemStack getItem(int slot) {
        return slot >= 0 && slot < SIZE ? items.get(slot) : ItemStack.EMPTY;
    }
    @Override public ItemStack removeItem(int slot, int amount) {
        ItemStack result = ContainerHelper.removeItem(items, slot, amount);
        if (!result.isEmpty()) setChanged();
        return result;
    }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }
    @Override public void setItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SIZE) return;
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) stack.setCount(getMaxStackSize());
        setChanged();
    }
    @Override public void setChanged() { }
    @Override public boolean stillValid(Player player) {
        return bird != null && bird.isAlive() && !bird.isRemoved() && player.isAlive()
            && player.level() == bird.level() && player.distanceToSqr(bird) <= 64.0
            && OwnerIdentity.matches(bird.getOwnerId(), player.getUUID());
    }
    @Override public boolean canPlaceItem(int slot, ItemStack stack) {
        // 不允许嵌套装入另一只机械鸟，避免递归数据结构及复制漏洞。
        return !stack.is(BirdItems.RECON_BIRD.get());
    }
    @Override public void clearContent() {
        for (int i = 0; i < SIZE; i++) items.set(i, ItemStack.EMPTY);
        setChanged();
    }
    /** NBT 使用原版 ContainerHelper 格式，保证实体与物品往返时保留组件。 */
    @Override public void save(CompoundTag tag) {
        // Registry-aware 物品序列化需要 HolderLookup.Provider；由实体保存入口提供。
    }
    @Override public void load(CompoundTag tag) { }
    public void saveItems(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ContainerHelper.saveAllItems(tag, items, registries);
    }
    public void loadItems(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        clearContent();
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
