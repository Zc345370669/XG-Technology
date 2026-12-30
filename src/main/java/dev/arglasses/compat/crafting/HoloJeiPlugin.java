package dev.arglasses.compat.crafting;

import dev.arglasses.ARGlasses;
import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.ui.BackpackScreen;
import dev.arglasses.ui.backpack.CraftBookPanel;
import java.util.Optional;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.runtime.IClickableIngredient;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/** JEI 独立发现此客户端入口。实际取材复用全息消息及许可验证。 */
@JeiPlugin
public final class HoloJeiPlugin implements IModPlugin {
    @Override public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime runtime) {
        var bookmarks = JeiBookmarks.bind(runtime);
        var cheat = JeiCheatAccess.bind();
        dev.arglasses.ui.ProjectedIngredients.bind(new dev.arglasses.ui.ProjectedIngredients.Catalog() {
            public boolean hasBookmarks() { return bookmarks!=null && bookmarks.available(); }
            public int revision() { return bookmarks==null ? 0 : bookmarks.revision(); }
            public java.util.List<dev.arglasses.ui.ProjectedIngredients.Bookmark> favorites() { return bookmarks.items(); }
            public void favorite(net.minecraft.world.item.ItemStack stack) { bookmarks.toggle(stack); }
            public boolean overlayEnabled() { return cheat == null || cheat.overlayEnabled(); }
            public boolean canToggleCheat() { return cheat != null; }
            public boolean cheatEnabled() { return cheat != null && cheat.enabled(); }
            public void toggleCheat() { if (cheat != null) cheat.toggle(); }
            public boolean take(net.minecraft.world.item.ItemStack item, boolean single) {
                if (cheat == null || !cheat.enabled()) return false;
                var helper = runtime.getIngredientManager().getIngredientHelper(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);
                var stack = helper.getCheatItemStack(item);
                if (!stack.isEmpty()) cheat.give(stack,single);
                return true;
            }
            public String query() { return runtime.getIngredientFilter().getFilterText(); }
            public void search(String text) { runtime.getIngredientFilter().setFilterText(text); }
            public java.util.List<net.minecraft.world.item.ItemStack> items() { return runtime.getIngredientFilter().getFilteredItemStacks(); }
            public void recipe(net.minecraft.world.item.ItemStack stack, boolean uses) {
                var role=uses ? mezz.jei.api.recipe.RecipeIngredientRole.INPUT : mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT;
                runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory().createFocus(role,mezz.jei.api.constants.VanillaTypes.ITEM_STACK,stack));
            }
        });
    }
    @Override public void onRuntimeUnavailable() { dev.arglasses.ui.ProjectedIngredients.bind(null); }

    @Override public ResourceLocation getPluginUid() { return ARGlasses.id("holocraft_jei"); }

    @Override public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        registration.addRecipeTransferHandler(new Transfer(registration.getTransferHelper()), RecipeTypes.CRAFTING);
    }

    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGuiScreenHandler(BackpackScreen.class, screen -> {
            if (screen.width<2 || screen.height<18) return null;
            var bounds = screen.ownsIngredientCatalog() ? new net.minecraft.client.renderer.Rect2i(0,0,screen.width,screen.height) : screen.recipeOverlayBounds();
            return new IGuiProperties() {
                @Override public Class<BackpackScreen> screenClass() { return BackpackScreen.class; }
                @Override public int guiLeft() { return bounds.getX(); }
                @Override public int guiTop() { return bounds.getY(); }
                @Override public int guiXSize() { return bounds.getWidth(); }
                @Override public int guiYSize() { return bounds.getHeight(); }
                @Override public int screenWidth() { return screen.width; }
                @Override public int screenHeight() { return screen.height; }
            };
        });
        registration.addGuiContainerHandler(BackpackScreen.class, new IGuiContainerHandler<BackpackScreen>() {
            @Override public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(
                    IClickableIngredientFactory factory, BackpackScreen screen, double x, double y) {
                if (!RecipeViewerTransfer.Viewer.JEI.enabled()) return Optional.empty();
                var item = screen.projectedIngredientAt(x,y);
                if (item.isEmpty()) item = screen.itemAt(x,y);
                return item.isEmpty() ? Optional.empty() : factory.createBuilder(item).buildWithArea((int)x - 8, (int)y - 8, 16, 16);
            }
        });
    }

    private record Transfer(IRecipeTransferHandlerHelper errors)
            implements IRecipeTransferHandler<BackpackMenu, RecipeHolder<CraftingRecipe>> {
        @Override public Class<? extends BackpackMenu> getContainerClass() { return BackpackMenu.class; }
        @Override public Optional<MenuType<BackpackMenu>> getMenuType() { return Optional.of(BackpackMenu.TYPE.get()); }
        @Override public RecipeType<RecipeHolder<CraftingRecipe>> getRecipeType() { return RecipeTypes.CRAFTING; }

        @Override public IRecipeTransferError transferRecipe(BackpackMenu menu, RecipeHolder<CraftingRecipe> recipe,
                IRecipeSlotsView view, Player player, boolean maxTransfer, boolean doTransfer) {
            switch (RecipeViewerTransfer.availability(RecipeViewerTransfer.Viewer.JEI, menu, recipe.value())) {
                case DISABLED -> { return errors.createInternalError(); }
                case GRID_TOO_SMALL -> { return errors.createUserErrorWithTooltip(CraftBookPanel.text("large")); }
                case MISSING -> { return errors.createUserErrorWithTooltip(CraftBookPanel.text("bridge_missing")); }
                case READY -> {
                    if (doTransfer) RecipeViewerTransfer.submit(menu, recipe, maxTransfer ? 64 : 1, false);
                }
            }
            return null;
        }
    }
}
