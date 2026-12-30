package dev.arglasses.compat.crafting;

import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.ui.BackpackScreen;
import dev.arglasses.ui.backpack.CraftClient;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import dev.emi.emi.api.widget.Bounds;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.crafting.CraftingRecipe;

/** EMI 配方请求与 JEI 相同，至多获得真实网格和当前玩家允许的材料。 */
@EmiEntrypoint
public final class HoloEmiPlugin implements EmiPlugin {
    @Override public void register(EmiRegistry registry) {
        registry.addRecipeHandler(BackpackMenu.TYPE.get(), new Transfer());
        registry.addStackProvider(BackpackScreen.class, (screen, x, y) -> {
            if (!RecipeViewerTransfer.Viewer.EMI.enabled()) return EmiStackInteraction.EMPTY;
            var item = screen.itemAt(x, y);
            // 键盘可查询配方，左右键由原版容器处理。
            return item.isEmpty() ? EmiStackInteraction.EMPTY : new EmiStackInteraction(EmiStack.of(item), null, false);
        });
        registry.addScreenBoundsProvider(BackpackScreen.class, screen -> {
            var area = screen.recipeOverlayBounds();
            return new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight());
        });
    }

    private static final class Transfer implements EmiRecipeHandler<BackpackMenu> {
        @Override public EmiPlayerInventory getInventory(AbstractContainerScreen<BackpackMenu> screen) {
            return new EmiPlayerInventory(CraftClient.eligible(screen.getMenu()).stream().map(EmiStack::of).toList());
        }

        @Override public boolean supportsRecipe(EmiRecipe recipe) {
            return RecipeViewerTransfer.Viewer.EMI.enabled() && recipe.getCategory() == VanillaEmiRecipeCategories.CRAFTING
                    && recipe.getBackingRecipe() != null && recipe.getBackingRecipe().value() instanceof CraftingRecipe;
        }

        @Override public boolean canCraft(EmiRecipe recipe, EmiCraftContext<BackpackMenu> context) {
            return supportsRecipe(recipe) && recipe.getBackingRecipe().value() instanceof CraftingRecipe crafting
                    && RecipeViewerTransfer.availability(RecipeViewerTransfer.Viewer.EMI, context.getScreenHandler(), crafting)
                    == RecipeViewerTransfer.Availability.READY;
        }

        @Override public boolean craft(EmiRecipe recipe, EmiCraftContext<BackpackMenu> context) {
            if (context.getDestination() == EmiCraftContext.Destination.CURSOR || !canCraft(recipe, context)) return false;
            RecipeViewerTransfer.submit(context.getScreenHandler(), recipe.getBackingRecipe(), context.getAmount(),
                    context.getDestination() == EmiCraftContext.Destination.INVENTORY);
            return true;
        }
    }
}
