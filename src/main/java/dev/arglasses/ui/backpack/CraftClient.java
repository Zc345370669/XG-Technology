package dev.arglasses.ui.backpack;

import dev.arglasses.craft.CraftInventory;
import dev.arglasses.craft.HoloCraftNetwork;
import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.storage.Favorites;
import dev.arglasses.ui.BackpackScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.neoforged.neoforge.network.PacketDistributor;

/** 本地材料提示使用同步库存。真实移动仍由服务端以同一菜单会话校验。 */
public final class CraftClient {
    private CraftClient() {}

    public static void request(BackpackMenu menu, HoloCraftNetwork.Action action, ResourceLocation id, int amount) {
        // JEI 配方界面临时替代背包屏幕，来源网络必须跟随菜单会话。
        String network=menu.clientCraftNetwork();
        PacketDistributor.sendToServer(new HoloCraftNetwork.Request(menu.containerId, menu.session(), menu.nextSequence(), action, id, amount, network));
    }

    public static List<ItemStack> eligible(BackpackMenu menu) {
        var items = new ArrayList<ItemStack>();
        var favorites = BackpackScreen.favoriteIds();
        int flags = menu.flags();
        for (int i = 1; i < menu.slots.size(); i++) {
            boolean valid = menu.craftInput(i) || i >= 9 && i < 36 || i >= 36 && i < 45 && (flags & 64) != 0
                    || i >= BackpackMenu.VANILLA_SLOTS && i < BackpackMenu.VANILLA_SLOTS + menu.writableSlots() && (flags & 32) != 0;
            if (!valid || (flags & 256) != 0 && menu.craftLocks().contains(i)) continue;
            var item = menu.getSlot(i).getItem();
            if (!item.isEmpty() && item.getComponentsPatch().isEmpty() && ((flags & 128) == 0 || !Favorites.contains(favorites, item)))
                items.add(item);
        }
        return items;
    }

    public static StackedContents supply(BackpackMenu menu) {
        var counts = new StackedContents();
        for (var item : eligible(menu)) counts.accountSimpleStack(item);
        return counts;
    }

    public static boolean canFill(BackpackMenu menu, CraftingRecipe recipe, StackedContents counts) {
        return (menu.flags() & 3) == 3 && !CraftInventory.pattern(recipe, menu.getGridWidth()).isEmpty()
                && counts.canCraft(recipe, null);
    }
}
