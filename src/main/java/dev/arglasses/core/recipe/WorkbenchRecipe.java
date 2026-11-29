package dev.arglasses.core.recipe;

import dev.arglasses.ARGlasses;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 工作台有序配方。原版先裁去外围空白，匹配时另行使用裁切前的网格尺寸。 */
public final class WorkbenchRecipe extends ShapedRecipe {
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, ARGlasses.ID);
    private static final Serializer BASE = new Serializer();
    public static final net.neoforged.neoforge.registries.DeferredHolder<RecipeSerializer<?>, RecipeSerializer<WorkbenchRecipe>> TYPE =
            SERIALIZERS.register("workbench_shaped", () -> new RecipeSerializer<WorkbenchRecipe>() {
                // 客户端配方书和服务器使用同一原版形状、通知与材料编码。
                @Override public com.mojang.serialization.MapCodec<WorkbenchRecipe> codec() {
                    return BASE.codec().xmap(WorkbenchRecipe::new, recipe -> recipe);
                }
                @Override public net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, WorkbenchRecipe> streamCodec() {
                    return BASE.streamCodec().map(WorkbenchRecipe::new, recipe -> recipe);
                }
            });

    private WorkbenchRecipe(ShapedRecipe recipe) {
        super(recipe.getGroup(), recipe.category(), recipe.pattern, recipe.getResultItem(null), recipe.showNotification());
    }

    @Override public RecipeSerializer<?> getSerializer() {
        return TYPE.get();
    }

    @Override public boolean canCraftInDimensions(int width, int height) {
        return width >= 3 && height >= 3 && super.canCraftInDimensions(width, height);
    }

    @Override public boolean matches(CraftingInput input, Level level) {
        GridSize grid = (GridSize) input;
        return canCraftInDimensions(Math.max(grid.arglasses$originalWidth(), input.width()),
                Math.max(grid.arglasses$originalHeight(), input.height())) && super.matches(input, level);
    }

    /** 只附加在每次新建的输入快照上，避免跨玩家或跨菜单共享匹配状态。 */
    public interface GridSize {
        int arglasses$originalWidth();
        int arglasses$originalHeight();
        void arglasses$originalSize(int width, int height);
    }
}
