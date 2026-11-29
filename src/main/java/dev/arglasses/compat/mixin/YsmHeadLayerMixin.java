package dev.arglasses.compat.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.arglasses.compat.YsmBridge;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在 YSM 2.6.5 完成动画后采样已核对的头戴物图层。 */
@Pseudo
@Mixin(targets = "com.elfmcys.yesstevemodel.oOO0Oo000ooooO0Oo00Oo000", remap = false)
abstract class YsmHeadLayerMixin {
    @Inject(method = "oOo0OO0O0o000OO0O000oo0o(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILcom/elfmcys/yesstevemodel/OOoOoO0o0o0o000OO0o0ooo0;FFFFFF)V",
            at = @At("TAIL"), require = 0, remap = false)
    private void arglasses$head(PoseStack pose, MultiBufferSource buffer, int light, @Coerce Object animated,
                                float a, float b, float c, float d, float e, float f, CallbackInfo info) {
        YsmBridge.headLayer(animated, pose, buffer, light, e, f);
    }
}
