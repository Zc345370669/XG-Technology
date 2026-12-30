package dev.arglasses.compat.crafting;

import dev.arglasses.craft.HoloCraftConfig;
import dev.arglasses.craft.HoloCraftNetwork;
import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.ui.backpack.CraftClient;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/** 配方浏览器只提交全息合成请求。实际库存、仓储和配方验证仍由服务端处理。 */
final class RecipeViewerTransfer {
    enum Viewer {
        JEI, EMI;
        boolean enabled() {
            return this == JEI ? HoloCraftConfig.JEI.get() : HoloCraftConfig.EMI.get();
        }
    }
    enum Availability { READY, DISABLED, GRID_TOO_SMALL, MISSING }
    private RecipeViewerTransfer() {}

    static Availability availability(Viewer viewer, BackpackMenu menu, CraftingRecipe recipe) {
        if (!viewer.enabled() || (menu.flags() & 3) != 3) return Availability.DISABLED;
        if (!recipe.canCraftInDimensions(menu.getGridWidth(), menu.getGridHeight())) return Availability.GRID_TOO_SMALL;
        if (CraftClient.canFill(menu, recipe, CraftClient.supply(menu))) return Availability.READY;
        // 配方界面没有完整实时仓储快照。只允许提交检查请求，服务端按真实库存原子填格。
        if ((menu.flags() & 512) != 0 && !dev.arglasses.craft.CraftInventory.pattern(recipe,menu.getGridWidth()).isEmpty())
            return Availability.READY;
        return Availability.MISSING;
    }

    static void submit(BackpackMenu menu, RecipeHolder<?> recipe, int requested, boolean inventory) {
        boolean batch = inventory && (menu.flags() & 4) != 0;
        int count = Math.clamp(requested, 1, batch ? menu.batchLimit() : 64);
        CraftClient.request(menu, batch ? HoloCraftNetwork.Action.BATCH : HoloCraftNetwork.Action.FILL, recipe.id(), count);
    }
}
