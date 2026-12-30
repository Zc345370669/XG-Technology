package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.craft.HoloCraftConfig;
import dev.arglasses.craft.HoloCraftProgress;
import dev.arglasses.craft.HoloCraftNetwork;
import dev.arglasses.craft.CraftInventory;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import java.util.concurrent.ThreadLocalRandom;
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
    private static final int GLASSES_SLOT_X = 16384;
    private final InventoryMenu vanilla;
    private final Player owner;
    private final net.minecraft.world.level.Level openingLevel;
    private final int capacity, writable;
    private final boolean serverSide;
    private boolean placingRecipe;
    private final TransientCraftingContainer craft;
    private final ResultContainer result = new ResultContainer();
    private final int grid, flags, batchLimit;
    private final long session;
    private final boolean unlockAnimation;
    private int sequence, outgoingSequence, quickCraftBudget, actionTick = -1, actionsThisTick;
    private int lastBatchTick = -100;
    private long quickCraftUntil;
    private java.util.Set<Integer> craftLocks = java.util.Set.of(); 
    private RecipeHolder<CraftingRecipe> matched;
    private HoloCraftProgress.Progress seen;


    public static void open(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu
                || Equipment.kind(Equipment.worn(player)) == null) return;
        int capacity = Storage.visibleSlots(player), writable = Storage.accessible(player);
        int grid = HoloCraftProgress.expanded(player) ? 3 : 2;
        int flags = HoloCraftConfig.flags(), limit = HoloCraftConfig.BATCH_LIMIT.get();
        long session = ThreadLocalRandom.current().nextLong();
        boolean animation = grid == 3 && HoloCraftProgress.get(player).pending();
        player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                new BackpackMenu(id, inventory, capacity, writable, Storage.contents(player), grid, flags, limit, session, animation),
                Component.translatable("screen.arglasses.backpack")), buf -> {
                    buf.writeVarInt(capacity);
                    buf.writeVarInt(writable);
                    buf.writeBoolean(grid == 3);
                    buf.writeVarInt(flags);
                    buf.writeVarInt(limit);
                    buf.writeLong(session);
                    buf.writeBoolean(animation);
                });
        if (player.containerMenu instanceof BackpackMenu menu) HoloCraftNetwork.sync(player, menu);
    }

    private static BackpackMenu client(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        int capacity=Math.clamp(buf.readVarInt(),0,StorageCapacity.MENU_LIMIT);
        int writable=Math.clamp(buf.readVarInt(),0,capacity);
        return new BackpackMenu(id, inventory, capacity, writable, new ItemStackHandler(capacity),
                buf.readBoolean() ? 3 : 2, buf.readVarInt(), Math.clamp(buf.readVarInt(), 1, 32), buf.readLong(), buf.readBoolean());
    }

    private BackpackMenu(int id, Inventory inventory, int capacity, int writable, ItemStackHandler storage,
                         int grid, int flags, int batchLimit, long session, boolean unlockAnimation) {
        super(TYPE.get(), id);
        this.capacity=capacity;
        this.writable=writable;
        owner = inventory.player;
        openingLevel = owner.level();
        boolean server = owner instanceof ServerPlayer;
        serverSide = server;
        this.grid = grid;
        this.flags = flags;
        this.batchLimit = batchLimit;
        this.session = session;
        this.unlockAnimation = unlockAnimation;
        // 保持已有库存槽号。新增的五格在眼镜槽之后，合成容器仍邻接九个真实输入位置。
        vanilla = new InventoryMenu(inventory, server, owner);
        craft = new TransientCraftingContainer(this, grid, grid);
        addSlot(new ResultSlot(owner, craft, result, 0, 151, 35) {
            @Override public void onTake(Player player, ItemStack stack) {
                var used = matched;
                placingRecipe = true;
                try {
                    super.onTake(player, stack);
                    if (player instanceof ServerPlayer serverPlayer && used != null) {
                        HoloCraftProgress.craftedRecipe(serverPlayer, used.id());
                    }
                } finally {
                    placingRecipe = false;
                    updateResult();
                }
            }
        });
        for (int i = 0; i < 4; i++) addCraftSlot(i);
        for (int i = 5; i < VANILLA_SLOTS; i++) addSlot(vanilla.getSlot(i));

        for (int i = 0; i < capacity; i++) {
            final boolean insertable=i<writable;
            addSlot(new SlotItemHandler(storage,i,EXTRA_SLOT_X+i*18,0) {
                @Override public boolean mayPlace(ItemStack stack) {return insertable && super.mayPlace(stack);}
                @Override public void setChanged() {
                    super.setChanged();
                    if(owner instanceof ServerPlayer player) Storage.changed(player);
                }
            });
        }
        // 扩展仓及原版槽索引不动，眼镜占用原有尾部的第一个网络索引。
        Container glasses = server ? new WornSlot((ServerPlayer) owner) : new SimpleContainer(1);
        addSlot(new Slot(glasses, Equipment.GLASSES_SLOT, GLASSES_SLOT_X, 0) {
            @Override public boolean mayPlace(ItemStack stack) { return Equipment.canEquip(stack); }
            @Override public int getMaxStackSize() { return 1; }
            @Override public boolean mayPickup(Player player) { return Equipment.canEquip(getItem()); }
        });
        for (int i = 4; i < grid * grid; i++) addCraftSlot(i);
    }

    private void addCraftSlot(int index) {
        addSlot(new Slot(craft, index, 98 + 18 * (index % grid), 18 + 18 * (index / grid)));
    }

    public int craftSlot(int position) { return position < 4 ? position + 1 : firstGlassesSlot() + position - 3; }
    public boolean craftInput(int slot) { return (slot > 0 && slot < 5) || (slot > firstGlassesSlot() && slot < slots.size()); }
    public long session() { return session; }
    public int nextSequence() { return ++outgoingSequence; }
    /** 配方查看器暂时替换界面时保留选择。此字段不参与服务端授权。 */
    private String clientCraftNetwork="";
    public String clientCraftNetwork() { return clientCraftNetwork; }
    public void clientCraftNetwork(String value) { clientCraftNetwork=value; }

    public int flags() { return flags; }
    public int batchLimit() { return batchLimit; }
    public boolean unlockAnimation() { return unlockAnimation; }
    public CraftingInput input() { return craft.asCraftInput(); }

    /** 会话随机数防止容器 ID 回绕后旧包生效，序号保证同一请求只执行一次。 */
    public boolean accept(ServerPlayer player, int container, long token, int seq) {
        if (container != containerId || token != session || seq <= sequence || !stillValid(player)) return false;
        sequence = seq;
        return allowAction(player);
    }

    public boolean allowAction(ServerPlayer player) {
        if (actionTick != player.tickCount) {
            actionTick = player.tickCount;
            actionsThisTick = 0;
        }
        return ++actionsThisTick <= 6;
    }

    public java.util.Set<Integer> craftLocks() { return craftLocks; }
    public void craftLocks(java.util.Set<Integer> value) { craftLocks = value; }

    public boolean allowBatch(ServerPlayer player) {
        if (player.tickCount - lastBatchTick < 3) return false;
        lastBatchTick = player.tickCount;
        return true;
    }

    public boolean markProgress(HoloCraftProgress.Progress state) {
        if (seen == state) return false;
        seen = state;
        return true;
    }

    public int extraSlots() { return capacity; }
    public int writableSlots() { return writable; }
    public int firstGlassesSlot() { return VANILLA_SLOTS + capacity; }

    @Override
    public boolean stillValid(Player player) {
        return player == owner && player.level() == openingLevel && player.isAlive() && !player.isSpectator()
                && (!serverSide || (Equipment.canEquip(Equipment.worn(player)) && Storage.accessible((ServerPlayer) player) == writable
                        && (grid != 3 || HoloCraftProgress.expanded((ServerPlayer) player))));
    }

    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (!stillValid(player) || type == ClickType.CLONE) return;
        if (slot == firstGlassesSlot() && type != ClickType.PICKUP && type != ClickType.QUICK_MOVE) return;
        if (slot == 0) {
            if (type == ClickType.CLONE || type == ClickType.THROW || (type == ClickType.QUICK_MOVE && serverSide && !HoloCraftConfig.BATCH.get())) return;
            if (type == ClickType.QUICK_MOVE && player instanceof ServerPlayer server && !allowBatch(server)) return;
            updateResult();
        }
        quickCraftBudget = batchLimit;
        quickCraftUntil = System.nanoTime() + 4_000_000;
        try {
            super.clicked(slot, button, type, player);
        } finally {
            quickCraftBudget = 0;
            if (slot == 0 && player instanceof ServerPlayer server) HoloCraftNetwork.syncProgressIfChanged(server, this);
        }
    }

    @Override
    public void handlePlacement(boolean maximum, RecipeHolder<?> recipe, ServerPlayer player) {
        if (player.containerMenu != this || !stillValid(player) || !getCarried().isEmpty()) return;
        if (recipe.value() instanceof CraftingRecipe) HoloCraftNetwork.placeNative(player, this, recipe.id(), maximum);
    }

    public boolean readyForUpgrade(ServerPlayer player) {
        return grid == 2 && HoloCraftProgress.expanded(player) && stillValid(player)
                && getCarried().isEmpty() && craft.isEmpty();
    }

    public void applyGrid(ItemStack[] stacks) {
        placingRecipe = true;
        try {
            for (int i = 0; i < grid * grid; i++) craft.setItem(i, stacks[craftSlot(i)]);
        } finally {
            placingRecipe = false;
            updateResult();
        }
    }

    /** 保持槽位写入期间的合成结果为旧值，提交或复原完毕一次重算。 */
    public boolean applyInventoryJournal(java.util.function.BooleanSupplier write) {
        if (!serverSide || placingRecipe) return false;
        placingRecipe = true;
        try {
            return write.getAsBoolean();
        } finally {
            placingRecipe = false;
            updateResult();
        }
    }

    /** 只在完整产物存在存放位置时才调用原版结果槽扣除材料。 */
    public ItemStack takeToInventory(ServerPlayer player, RecipeHolder<CraftingRecipe> expected) {
        if (!stillValid(player) || !getCarried().isEmpty()) return ItemStack.EMPTY;
        updateResult();
        if (matched == null || expected != null && !matched.id().equals(expected.id())) return ItemStack.EMPTY;
        var slot = getSlot(0);
        ItemStack original = slot.getItem().copy();
        if (original.isEmpty() || !CraftInventory.storeResult(player, this, original)) return ItemStack.EMPTY;
        slot.setByPlayer(ItemStack.EMPTY, original);
        slot.onQuickCraft(ItemStack.EMPTY, original);
        slot.onTake(player, original);
        return original;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        if (index == 0) {
            if (!(player instanceof ServerPlayer server) || quickCraftBudget <= 0
                    || quickCraftBudget < batchLimit && System.nanoTime() >= quickCraftUntil) return ItemStack.EMPTY;
            quickCraftBudget--;
            return takeToInventory(server, null);
        }
        if (craftInput(index)) {
            var original = stack.copy();
            if (!moveItemStackTo(stack, 9, 45, false)
                    && !moveItemStackTo(stack, VANILLA_SLOTS, VANILLA_SLOTS + writable, false)) return ItemStack.EMPTY;
            if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, original);
            else slot.setChanged();
            updateResult();
            return original;
        }
        if (index < InventoryMenu.INV_SLOT_START || index == InventoryMenu.SHIELD_SLOT) {
            return vanilla.quickMoveStack(player, index);
        }
        if (index < VANILLA_SLOTS) {
            EquipmentSlot target = player.getEquipmentSlotForItem(stack);
            if ((target.isArmor() && !slots.get(8 - target.getIndex()).hasItem())
                    || (target == EquipmentSlot.OFFHAND && !slots.get(45).hasItem())) {
                return vanilla.quickMoveStack(player, index);
            }
            if (writable == 0) return vanilla.quickMoveStack(player,index);
        }
        ItemStack original = stack.copy();
        if (index == firstGlassesSlot()) {
            // The attachment is cleared only after a destination has been secured.
            ItemStack transfer = original.copy();
            if (!moveItemStackTo(transfer, 9, 45, false) || !transfer.isEmpty()) return ItemStack.EMPTY;
            slot.setByPlayer(ItemStack.EMPTY, original);
            return original;
        }
        int start = index >= VANILLA_SLOTS ? 9 : VANILLA_SLOTS;
        int end = index >= VANILLA_SLOTS ? 45 : VANILLA_SLOTS+writable;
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
        var input = input();
        var level = server.serverLevel();
        matched = null;
        ItemStack stack = ItemStack.EMPTY;
        if (!input.isEmpty()) {
            var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
            if (recipe.isPresent() && result.setRecipeUsed(level, server, recipe.get())) {
                var candidate = recipe.get().value().assemble(input, level.registryAccess());
                if (candidate.isItemEnabled(level.enabledFeatures())) {
                    stack = candidate;
                    matched = recipe.get();
                }
            }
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
        if (serverSide) {
            placingRecipe = true;
            try {
                clearContainer(player, craft);
            } finally {
                placingRecipe = false;
            }
        }
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index != 0 && slot.index != firstGlassesSlot();
    }

    @Override public boolean canDragTo(Slot slot) { return slot.index != 0 && slot.index != firstGlassesSlot(); }
    @Override public void fillCraftSlotsStackedContents(StackedContents contents) { craft.fillStackedContents(contents); }
    @Override public void clearCraftingContent() { craft.clearContent(); result.clearContent(); }
    @Override public boolean recipeMatches(RecipeHolder<CraftingRecipe> recipe) { return recipe.value().matches(input(), owner.level()); }
    @Override public int getResultSlotIndex() { return 0; }
    @Override public int getGridWidth() { return grid; }
    @Override public int getGridHeight() { return grid; }
    @Override public int getSize() { return grid * grid + 1; }
    @Override public RecipeBookType getRecipeBookType() { return RecipeBookType.CRAFTING; }
    @Override public boolean shouldMoveToInventory(int index) { return craftInput(index); }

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
