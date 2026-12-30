package dev.arglasses.compat.crafting;

import dev.arglasses.compat.OptionalHosts;
import dev.arglasses.storage.BackpackMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.CraftingRecipe;

/** 专用于显式启用的本地游戏验证，使用实际配方与服务端菜单载荷。 */
public final class RecipeViewerFixture {
    private RecipeViewerFixture() {}

    public static void submitBread(Minecraft client, BackpackMenu menu, boolean inventory) {
        if (!"recipe-bridges".equals(System.getProperty("arglasses.fieldQa")) || client.getSingleplayerServer() == null)
            throw new IllegalStateException("Recipe viewer fixture requires a local QA session");
        var host = inventory ? RecipeViewerTransfer.Viewer.EMI : RecipeViewerTransfer.Viewer.JEI;
        if (!OptionalHosts.installed(inventory ? "emi" : "jei")) throw new IllegalStateException("Missing recipe viewer");
        var bread = client.level.getRecipeManager().byKey(ResourceLocation.withDefaultNamespace("bread")).orElseThrow();
        if (!(bread.value() instanceof CraftingRecipe recipe)
                || RecipeViewerTransfer.availability(host, menu, recipe) != RecipeViewerTransfer.Availability.READY)
            throw new IllegalStateException("Unable to fill the actual bread recipe");
        RecipeViewerTransfer.submit(menu, bread, 1, inventory);
    }
}
