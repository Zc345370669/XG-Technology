package dev.arglasses.core.recipe.mixin;

import dev.arglasses.core.recipe.WorkbenchRecipe.GridSize;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 记录原始合成网格尺寸，原版及其他模组依然得到相同的裁切图案和配方结果。 */
@Mixin(CraftingInput.class)
abstract class CraftingGridMixin implements GridSize {
    @Unique private int arglasses$width, arglasses$height;

    @Inject(method = "ofPositioned", at = @At("RETURN"))
    private static void arglasses$rememberSize(int width, int height, List<ItemStack> items,
                                               CallbackInfoReturnable<CraftingInput.Positioned> callback) {
        var input = callback.getReturnValue().input();
        if (!input.isEmpty()) ((GridSize) input).arglasses$originalSize(width, height);
    }

    @Override public int arglasses$originalWidth() { return arglasses$width; }
    @Override public int arglasses$originalHeight() { return arglasses$height; }
    @Override public void arglasses$originalSize(int width, int height) {
        arglasses$width = width;
        arglasses$height = height;
    }
}
