package dev.arglasses.warehouse;

import java.util.List;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 在真实 Minecraft 物品组件和 NBT 上验证库存提交与旧版仓储读取。 */
public final class WarehouseIntegrityChecks {
    private static final class Stock implements InventoryTransaction.Stock {
        final ItemStack[] contents;
        boolean failAfterWrite;
        Stock(ItemStack... contents) { this.contents = contents; }
        public int slots() { return contents.length; }
        public ItemStack get(int slot) { return contents[slot]; }
        public int room(int slot, ItemStack sample) { return Math.max(0, sample.getMaxStackSize() - contents[slot].getCount()); }
        public void set(int slot, ItemStack stack) {
            contents[slot] = stack.copy();
            if (failAfterWrite) {
                failAfterWrite = false;
                throw new IllegalStateException("test fixture: failure after actual slot write");
            }
        }
        InventoryTransaction.Slot slot(int slot) { return new InventoryTransaction.Slot(this, slot); }
    }

    public static void main(String[] args) {
        // JavaExec 没有 Forge 启动器，建立空模组列表以初始化原版物品注册表。
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), java.util.Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemStack plain = new ItemStack(Items.STICK, 20);
        ItemStack named = new ItemStack(Items.STICK, 12);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("test component"));
        var source = new Stock(plain, named);
        var dest = new Stock(new ItemStack(Items.STICK, 60));
        check(move(source, dest, plain, 20, true) == 4, "partial destination capacity");
        check(source.get(0).getCount() == 16 && dest.get(0).getCount() == 64, "exact partial move");
        check(ItemStack.matches(named, source.get(1)), "component identity");
        check(move(source, dest, plain, 20, true) == 0, "full destination");
        dest.contents[0] = ItemStack.EMPTY;
        check(move(source, dest, plain, 5, false) == 0, "authorization changed");
        check(source.get(0).getCount() == 16 && dest.get(0).isEmpty(), "validation does not mutate");
        dest.failAfterWrite = true;
        check(move(source, dest, plain, 5, true) == 0, "reported failure");
        check(source.get(0).getCount() == 16 && dest.get(0).isEmpty(), "rollback after setter already wrote");
        var transaction = new InventoryTransaction();
        check(transaction.replace(source.slot(0), source.get(0), ItemStack.EMPTY), "stage source");
        source.contents[0] = plain.copyWithCount(9);
        check(!transaction.commit(() -> true) && source.get(0).getCount() == 9, "stale slot rejection");
        var future = new CompoundTag();
        future.putInt("version", WarehouseStore.DATA_VERSION + 1);
        future.putString("foreign_data", "must survive");
        var futureStore = WarehouseStore.load(future, null);
        check(futureStore.readOnly() && futureStore.save(new CompoundTag(), null).equals(future), "future data preserved");
        checkLegacy();
        System.out.println("Warehouse integrity checks passed (partial/full capacity, item components, authorization, rollback, stale slot, old and future saves)");
    }

    private static void checkLegacy() {
        UUID owner = UUID.randomUUID(), impostor = UUID.randomUUID(), networkId = UUID.randomUUID();
        var old = new CompoundTag();
        old.putInt("version", 1);
        var networks = new ListTag();
        var network = new CompoundTag();
        network.putUUID("id", networkId);
        network.putUUID("owner", owner);
        var members = new ListTag();
        for (UUID id : List.of(owner, impostor)) {
            var member = new CompoundTag();
            member.putUUID("id", id);
            member.putString("access", id.equals(owner) ? "READ" : "OWNER");
            members.add(member);
        }
        network.put("members", members);
        networks.add(network);
        old.put("networks", networks);
        var bindings = new ListTag();
        var binding = new CompoundTag();
        binding.putUUID("id", UUID.randomUUID());
        binding.putUUID("network", networkId);
        binding.putString("dimension", "minecraft:overworld");
        bindings.add(binding);
        old.put("bindings", bindings);
        var store = WarehouseStore.load(old, null);
        check(store.network(networkId).access(owner) == WarehouseStore.Access.OWNER, "owner restored");
        check(store.network(networkId).access(impostor) == null, "forged owner not restored");
        var saved = store.save(new CompoundTag(), null);
        check(saved.getList("bindings", Tag.TAG_COMPOUND).size() == 1
                && saved.getList("bindings", Tag.TAG_COMPOUND).getCompound(0).getString("identity").isEmpty(),
                "legacy binding retained without granting a new identity");
    }

    private static int move(Stock source, Stock destination, ItemStack sample, int count, boolean authorize) {
        return InventoryTransaction.move(List.of(source.slot(0), source.slot(1)), List.of(destination.slot(0)),
                sample, count, () -> authorize);
    }

    private static void check(boolean condition, String assertion) {
        if (!condition) throw new AssertionError(assertion);
    }
}
