package dev.arglasses.craft;

import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.storage.Favorites;
import dev.arglasses.warehouse.WarehouseService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** 生效前在真实菜单槽的副本上规划。远程材料与本地槽同用一个提交日志。 */
public final class CraftInventory {
    public enum Status { READY, MATERIALS, SPACE, MANUAL, DISABLED }
    public record Availability(Status status, int possible, int missing, int main, int extra, int grid, int warehouse) {
        public Availability(Status status, int possible, int missing, int main, int extra, int grid) {
            this(status, possible, missing, main, extra, grid, 0);
        }
    }
    public record Position(int slot, Ingredient ingredient) {}

    private final BackpackMenu menu;
    private final ItemStack[] before;
    private final ItemStack[] work;
    private final List<Integer> destinations = new ArrayList<>();
    private final List<Integer> sources = new ArrayList<>();
    private final List<Group> groups = new ArrayList<>();
    private int mainCount, extraCount, gridCount, warehouseCount;
    private WarehouseService.CraftMaterials warehouse;
    private ItemStack[] remoteWork = new ItemStack[0];

    private static final class Group {
        final ItemStack kind;
        final List<Integer> slots = new ArrayList<>();
        final List<Integer> remote = new ArrayList<>();
        int count;
        Group(ItemStack kind) { this.kind = kind; }
    }

    private CraftInventory(BackpackMenu menu) {
        this.menu = menu;
        before = new ItemStack[menu.slots.size()];
        for (int slot = 9; slot < 45; slot++) copy(slot);
        for (int i = 0; i < menu.writableSlots(); i++) copy(BackpackMenu.VANILLA_SLOTS + i);
        for (int i = 0; i < menu.getGridWidth() * menu.getGridHeight(); i++) copy(menu.craftSlot(i));
        work = before.clone();
        if (HoloCraftConfig.STORE_EXPANSION_FIRST.get()) range(destinations, BackpackMenu.VANILLA_SLOTS, menu.firstGlassesSlot());
        range(destinations, 9, 36);
        if (HoloCraftConfig.STORE_HOTBAR.get()) range(destinations, 36, 45);
        if (!HoloCraftConfig.STORE_EXPANSION_FIRST.get()) range(destinations, BackpackMenu.VANILLA_SLOTS, menu.firstGlassesSlot());
    }

    private void copy(int slot) { before[slot] = menu.getSlot(slot).getItem().copy(); }

    private void range(List<Integer> slots, int start, int end) {
        for (int slot = start; slot < end; slot++) if (before[slot] != null) slots.add(slot);
    }

    private void findMaterials(ServerPlayer player, List<Position> needed) {
        for (int i = 0; i < menu.getGridWidth() * menu.getGridHeight(); i++) sources.add(menu.craftSlot(i));
        if (HoloCraftConfig.USE_EXPANSION.get() && HoloCraftConfig.EXPANSION_FIRST.get())
            range(sources, BackpackMenu.VANILLA_SLOTS, menu.firstGlassesSlot());
        range(sources, 9, 36);
        if (HoloCraftConfig.USE_HOTBAR.get()) range(sources, 36, 45);
        if (HoloCraftConfig.USE_EXPANSION.get() && !HoloCraftConfig.EXPANSION_FIRST.get())
            range(sources, BackpackMenu.VANILLA_SLOTS, menu.firstGlassesSlot());
        var favorites = HoloCraftConfig.PROTECT_FAVORITES.get() ? Favorites.items(player) : java.util.Set.<net.minecraft.resources.ResourceLocation>of();
        var locks = HoloCraftConfig.PROTECT_LOCKS.get() ? CraftLocks.get(player) : java.util.Set.<Integer>of();
        for (int slot : sources) {
            if (locks.contains(slot)) continue;
            var item = before[slot];
            if (item.isEmpty() || !item.getComponentsPatch().isEmpty() || Favorites.contains(favorites, item)) continue;
            if (needed.stream().noneMatch(position -> position.ingredient().test(item))) continue;
            if (menu.craftInput(slot)) gridCount += item.getCount();
            else if (slot >= BackpackMenu.VANILLA_SLOTS) extraCount += item.getCount();
            else mainCount += item.getCount();
            var group = groups.stream().filter(entry -> ItemStack.isSameItemSameComponents(entry.kind, item)).findFirst().orElse(null);
            if (group == null) {
                group = new Group(item);
                groups.add(group);
            }
            group.count += item.getCount();
            group.slots.add(slot);
        }
    }

    public static List<Position> pattern(CraftingRecipe recipe, int width) {
        if (!recipe.canCraftInDimensions(width, width)) return List.of();
        if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) return List.of();
        int stride = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : width;
        var positions = new ArrayList<Position>();
        var ingredients = recipe.getIngredients();
        for (int i = 0; i < ingredients.size() && i < width * width; i++) {
            if (!ingredients.get(i).isEmpty()) positions.add(new Position(i / stride * width + i % stride, ingredients.get(i)));
        }
        return List.copyOf(positions);
    }

    public static Availability inspect(ServerPlayer player, BackpackMenu menu, CraftingRecipe recipe, int count, boolean change, String network) {
        var pattern = pattern(recipe, menu.getGridWidth());
        if (pattern.isEmpty()) return new Availability(Status.MANUAL, 0, 0, 0, 0, 0);
        if (change && (!HoloCraftConfig.ENABLED.get() || !HoloCraftConfig.AUTO_FILL.get()))
            return new Availability(Status.DISABLED, 0, 0, 0, 0, 0);
        var plan = new CraftInventory(menu);
        plan.findMaterials(player, pattern);
        if (!HoloCraftConfig.WAREHOUSE.get()) return plan.fill(player, recipe, pattern, count, change);
        var local = plan.fill(player, recipe, pattern, count, false);
        if (change && local.possible() >= count && missing(plan.match(pattern, count, true)) == 0)
            return plan.fill(player, recipe, pattern, count, true);
        // 试算阶段只读取现有槽。一次合并规划不足的批量材料，不预取到玩家背包。
        plan.includeWarehouse(player, pattern, network);
        return plan.fill(player, recipe, pattern, count, change);
    }

    private void includeWarehouse(ServerPlayer player, List<Position> pattern, String network) {
        warehouse = WarehouseCraftBridge.materials(player, pattern, network);
        remoteWork = warehouse.stacks().toArray(ItemStack[]::new);
        for (int i = 0; i < remoteWork.length; i++) {
            var stack = remoteWork[i];
            var group = groups.stream().filter(g -> ItemStack.isSameItemSameComponents(g.kind,stack)).findFirst().orElse(null);
            if (group == null) { group = new Group(stack); groups.add(group); }
            group.count += stack.getCount();
            group.remote.add(i);
            warehouseCount += stack.getCount();
        }
    }

    private Availability fill(ServerPlayer player, CraftingRecipe recipe, List<Position> pattern, int count, boolean change) {
        // 先做理论计数。九个位置共享容量，重复或交叠标签也只用同一份真实库存。
        int low = 0, high = (gridCount + mainCount + extraCount + warehouseCount) / pattern.size();
        while (low < high) {
            int middle = (high + low + 1) / 2;
            if (missing(match(pattern, middle, false)) == 0) low = middle;
            else high = middle - 1;
        }
        int possible = low;
        int missingOne = missing(match(pattern, 1, true));
        if (missingOne > 0) return availability(Status.MATERIALS, possible, missingOne);
        if (!change) return availability(Status.READY, possible, 0);
        int rounds = Math.min(Math.min(64, possible), count);
        if (count == 64) {
            while (rounds > 1 && missing(match(pattern, rounds, true)) > 0) rounds--;
        }
        int[] chosen = match(pattern, rounds, true);
        if (missing(chosen) > 0 || count != 64 && rounds < count)
            return availability(Status.MATERIALS, possible, Math.max(1, missing(chosen)));
        var staged = NonNullList.withSize(menu.getGridWidth() * menu.getGridHeight(), ItemStack.EMPTY);
        for (int i = 0; i < chosen.length; i++) {
            var group = groups.get(chosen[i]);
            take(group, rounds);
            staged.set(pattern.get(i).slot(), group.kind.copyWithCount(rounds));
        }
        var recipeInput = CraftingInput.of(menu.getGridWidth(), menu.getGridHeight(), staged);
        if (!recipe.matches(recipeInput, player.level())) return availability(Status.MANUAL, possible, 0);
        for (int i = 0; i < staged.size(); i++) {
            int slot = menu.craftSlot(i);
            var returned = work[slot];
            work[slot] = staged.get(i);
            if (!offer(returned)) return availability(Status.SPACE, possible, 0);
        }
        var local = new ArrayList<WarehouseService.LocalSlotEdit>();
        for (int i = 1; i < work.length; i++) {
            if (before[i] != null && !ItemStack.matches(before[i],work[i]))
                local.add(new WarehouseService.LocalSlotEdit(i,before[i],work[i]));
        }
        return availability(WarehouseService.commitCraftPlan(player,menu,local,warehouse,remoteWork)
                ? Status.READY : Status.MATERIALS, possible, 0);
    }

    private Availability availability(Status status, int possible, int missing) {
        return new Availability(status, possible, missing, mainCount, extraCount, gridCount, warehouseCount);
    }

    /** 有容量的增广匹配：把每个材料组展开为最多九个位置，优先使用当前合成区。 */
    private int[] match(List<Position> pattern, int amount, boolean respectStack) {
        var units = new ArrayList<Integer>();
        for (int i = 0; i < groups.size(); i++) {
            var group = groups.get(i);
            if (respectStack && amount > group.kind.getMaxStackSize()) continue;
            int end = Math.min(pattern.size(), group.count / amount);
            for (int j = 0; j < end; j++) units.add(i);
        }
        int[] owner = new int[units.size()], result = new int[pattern.size()];
        Arrays.fill(owner, -1);
        Arrays.fill(result, -1);
        for (int i = 0; i < pattern.size(); i++) assign(i, pattern, units, owner, new boolean[owner.length]);
        for (int i = 0; i < owner.length; i++) if (owner[i] >= 0) result[owner[i]] = units.get(i);
        return result;
    }

    private boolean assign(int position, List<Position> pattern, List<Integer> units, int[] owner, boolean[] tried) {
        var needed = pattern.get(position).ingredient();
        for (int i = 0; i < units.size(); i++) {
            if (tried[i] || !needed.test(groups.get(units.get(i)).kind)) continue;
            tried[i] = true;
            if (owner[i] < 0 || assign(owner[i], pattern, units, owner, tried)) {
                owner[i] = position;
                return true;
            }
        }
        return false;
    }

    private static int missing(int[] matches) {
        int count = 0;
        for (int group : matches) if (group == -1) count++;
        return count;
    }

    private void take(Group group, int amount) {
        for (int slot : group.slots) {
            int used = Math.min(amount, work[slot].getCount());
            if (used == 0) continue;
            work[slot] = work[slot].copyWithCount(work[slot].getCount() - used);
            amount -= used;
            if (amount == 0) return;
        }
        for (int index : group.remote) {
            int used = Math.min(amount,remoteWork[index].getCount());
            remoteWork[index] = remoteWork[index].copyWithCount(remoteWork[index].getCount()-used);
            amount -= used;
            if (amount == 0) return;
        }
    }

    private boolean offer(ItemStack item) {
        if (item.isEmpty()) return true;
        int remaining = item.getCount();
        for (boolean empty : new boolean[]{false, true}) {
            for (int slot : destinations) {
                var current = work[slot];
                if (current.isEmpty() != empty || !empty && !ItemStack.isSameItemSameComponents(item, current)) continue;
                var target = menu.getSlot(slot);
                if (!target.mayPlace(item)) continue;
                int inserted = Math.min(remaining, target.getMaxStackSize(item) - current.getCount());
                if (inserted <= 0) continue;
                work[slot] = item.copyWithCount(current.getCount() + inserted);
                remaining -= inserted;
                if (remaining == 0) return true;
            }
        }
        return false;
    }

    private void apply(boolean grid) {
        for (int slot : destinations) {
            if (!ItemStack.matches(before[slot], work[slot])) menu.getSlot(slot).set(work[slot]);
        }
        // 配置可以禁止写快捷栏空位，但已经选择作为材料来源的格仍须扣减。
        for (int slot : sources) {
            if (!menu.craftInput(slot) && !destinations.contains(slot) && !ItemStack.matches(before[slot], work[slot]))
                menu.getSlot(slot).set(work[slot]);
        }
        if (grid) menu.applyGrid(work);
    }

    public static boolean clear(BackpackMenu menu) {
        var plan = new CraftInventory(menu);
        for (int i = 0; i < menu.getGridWidth() * menu.getGridHeight(); i++) {
            int slot = menu.craftSlot(i);
            if (!plan.offer(plan.work[slot])) return false;
            plan.work[slot] = ItemStack.EMPTY;
        }
        plan.apply(true);
        return true;
    }

    /** 只读容量检查，防止 offer 部分写入后转仓储导致重复。 */
    private boolean canOffer(ItemStack item) {
        int remaining = item.getCount();
        for (boolean empty : new boolean[]{false, true}) {
            for (int slot : destinations) {
                var current = work[slot];
                if (current.isEmpty() != empty || !empty && !ItemStack.isSameItemSameComponents(item, current)) continue;
                var target = menu.getSlot(slot);
                if (!target.mayPlace(item)) continue;
                remaining -= Math.min(remaining, target.getMaxStackSize(item) - current.getCount());
                if (remaining <= 0) return true;
            }
        }
        return false;
    }

    public static boolean storeResult(ServerPlayer player, BackpackMenu menu, ItemStack item) {
        var plan = new CraftInventory(menu);
        if (plan.offer(item)) {
            plan.apply(false);
            return true;
        }
        // 玩家主动启用仓储输出且完整产物可全部放入时才接管，否则保持原背包输出失败。
        if (HoloCraftConfig.WAREHOUSE_OUTPUT.get() && !plan.canOffer(item)
                && dev.arglasses.warehouse.WarehouseService.insertCraftOutput(player, item)) return true;
        return false;
    }
}
