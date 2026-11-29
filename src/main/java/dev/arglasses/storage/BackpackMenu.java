package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 【模块关系】玩家持久附件 -> 服务端容器 -> 原版槽位协议 -> 客户端投影
 * 库存槽 ID、合成配方与点击均由服务端管理，客户端平面变换与序列化互相独立。
 */
public final class BackpackMenu extends RecipeBookMenu<CraftingInput, CraftingRecipe> {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ARGlasses.ID);
    public static final Supplier<MenuType<BackpackMenu>> TYPE =
            MENUS.register("backpack", () -> IMenuTypeExtension.create(BackpackMenu::client));
    public static final int VANILLA_SLOTS = 46;
    // Unique synthetic coordinates used only by AbstractContainerScreen's native slot renderer.
    // The projected geometry never relies on these coordinates.
    private static final int EXTRA_SLOT_X = 256;
    private static final int GLASSES_SLOT_X = 1300;
    private final InventoryMenu vanilla;
    private final Player owner;
    private final net.minecraft.world.level.Level openingLevel;
    private final int capacity;
    private final boolean serverSide;
    private boolean placingRecipe;

    public static void open(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isCreative() || player.containerMenu != player.inventoryMenu
                || Equipment.kind(Equipment.worn(player)) == null) return;
        int capacity = Storage.accessible(player);
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                new BackpackMenu(id, inventory, capacity, Storage.contents(player)),
                Component.translatable("screen.arglasses.backpack")), buf -> buf.writeVarInt(capacity));
    }

    private static BackpackMenu client(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        int capacity = Math.clamp(buf.readVarInt(), 0, StorageCapacity.BACKPACK_EXTRA);
        return new BackpackMenu(id, inventory, capacity, new ItemStackHandler(capacity));
    }

    private BackpackMenu(int id, Inventory inventory, int capacity, ItemStackHandler storage) {
        super(TYPE.get(), id);
        this.capacity = capacity;
        owner = inventory.player;
        openingLevel = owner.level();
        boolean server = owner instanceof ServerPlayer;
        serverSide = server;
        // Use vanilla's actual ResultSlot, ArmorSlot, offhand and player inventory slots. The
        // private crafting container forwards changes to this menu's own network container ID.
        vanilla = new InventoryMenu(inventory, server, owner) {
            @Override
            public void slotsChanged(Container changed) {
                BackpackMenu.this.slotsChanged(changed);
            }
        };
        for (Slot slot : vanilla.slots) addSlot(slot);
        for (int i = 0; i < capacity; i++) {
            addSlot(new SlotItemHandler(storage, i, EXTRA_SLOT_X + i * 18, 0));
        }
        // 扩展仓及原版槽索引不动，眼镜占用原有尾部的第一个网络索引。
        Container glasses = server ? new WornSlot((ServerPlayer) owner) : new SimpleContainer(1);
        addSlot(new Slot(glasses, Equipment.GLASSES_SLOT, GLASSES_SLOT_X, 0) {
            @Override public boolean mayPlace(ItemStack stack) { return Equipment.canEquip(stack); }
            @Override public int getMaxStackSize() { return 1; }
            @Override public boolean mayPickup(Player player) { return Equipment.canEquip(getItem()); }
        });
    }

    public int extraSlots() { return capacity; }
    public int firstGlassesSlot() { return VANILLA_SLOTS + capacity; }

    @Override
    public boolean stillValid(Player player) {
        return player == owner && player.level() == openingLevel && player.isAlive() && !player.isSpectator() && !player.isCreative()
                && (!serverSide || (Equipment.canEquip(Equipment.worn(player)) && Storage.accessible((ServerPlayer) player) == capacity));
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (!stillValid(player)) return;
        if (slot >= firstGlassesSlot() && type != ClickType.PICKUP && type != ClickType.QUICK_MOVE) return;
        super.clicked(slot, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        if (index < InventoryMenu.INV_SLOT_START || index == InventoryMenu.SHIELD_SLOT) {
            return vanilla.quickMoveStack(player, index);
        }
        if (index < VANILLA_SLOTS) {
            EquipmentSlot target = player.getEquipmentSlotForItem(stack);
            if ((target.isArmor() && !slots.get(8 - target.getIndex()).hasItem())
                    || (target == EquipmentSlot.OFFHAND && !slots.get(45).hasItem())) {
                return vanilla.quickMoveStack(player, index);
            }
            if (capacity == 0) return vanilla.quickMoveStack(player, index);
        }
        ItemStack original = stack.copy();
        if (index >= firstGlassesSlot()) {
            // The attachment is cleared only after a destination has been secured.
            ItemStack transfer = original.copy();
            if (!moveItemStackTo(transfer, 9, 45, false) || !transfer.isEmpty()) return ItemStack.EMPTY;
            slot.setByPlayer(ItemStack.EMPTY, original);
            return original;
        }
        int start = index >= VANILLA_SLOTS ? 9 : VANILLA_SLOTS;
        int end = index >= VANILLA_SLOTS ? 45 : firstGlassesSlot();
        if (!moveItemStackTo(stack, start, end, false)) {
            return index < VANILLA_SLOTS ? vanilla.quickMoveStack(player, index) : ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, original);
        else slot.setChanged();
        return original;
    }

    @Override
    public void slotsChanged(Container changed) {
        if (!placingRecipe) updateResult();
    }

    private void updateResult() {
        if (!(owner instanceof ServerPlayer server)) return;
        var input = vanilla.getCraftSlots().asCraftInput();
        var level = server.serverLevel();
        var result = (ResultContainer) vanilla.getSlot(0).container;
        ItemStack stack = ItemStack.EMPTY;
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (recipe.isPresent() && result.setRecipeUsed(level, server, recipe.get())) {
            var candidate = recipe.get().value().assemble(input, level.registryAccess());
            if (candidate.isItemEnabled(level.enabledFeatures())) stack = candidate;
        }
        result.setItem(0, stack);
    }

    @Override protected void beginPlacingRecipe() { placingRecipe = true; }
    @Override protected void finishPlacingRecipe(RecipeHolder<CraftingRecipe> recipe) {
        placingRecipe = false;
        updateResult();
    }

    @Override public void removed(Player player) {
        super.removed(player);
        vanilla.removed(player);
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index != 0 && slot.index < firstGlassesSlot();
    }

    @Override public boolean canDragTo(Slot slot) { return slot.index < firstGlassesSlot(); }
    @Override public void fillCraftSlotsStackedContents(StackedContents contents) { vanilla.fillCraftSlotsStackedContents(contents); }
    @Override public void clearCraftingContent() { vanilla.clearCraftingContent(); }
    @Override public boolean recipeMatches(RecipeHolder<CraftingRecipe> recipe) { return vanilla.recipeMatches(recipe); }
    @Override public int getResultSlotIndex() { return 0; }
    @Override public int getGridWidth() { return 2; }
    @Override public int getGridHeight() { return 2; }
    @Override public int getSize() { return 5; }
    @Override public RecipeBookType getRecipeBookType() { return RecipeBookType.CRAFTING; }
    @Override public boolean shouldMoveToInventory(int index) { return index != 0; }

    private static final class WornSlot extends SimpleContainer {
        private final ServerPlayer player;
        private WornSlot(ServerPlayer player) {
            super(1);
            this.player = player;
        }

        @Override public ItemStack getItem(int slot) {
            return slot == Equipment.GLASSES_SLOT ? Equipment.worn(player) : ItemStack.EMPTY;
        }

        @Override public ItemStack removeItem(int slot, int count) {
            if (count < 1) return ItemStack.EMPTY;
            ItemStack stack = getItem(slot);
            if (!stack.isEmpty()) setItem(slot, ItemStack.EMPTY);
            return stack;
        }

        @Override public void setItem(int slot, ItemStack stack) {
            if (slot == Equipment.GLASSES_SLOT) Equipment.setWorn(player, stack);
        }
    }
}
