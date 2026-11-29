package dev.arglasses.compat.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.arglasses.client.optic.OpticHud;
import dev.arglasses.client.optic.TaczOpticGeometry;
import dev.arglasses.client.optic.OpticPolicy.Mode;
import dev.arglasses.client.optic.OpticPolicy.View;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TaCZ 报告实际进入的渲染路径。光学镜通过宿主提供的顶点回调计算屏幕覆盖范围。 */
final class TaczOpticMixins {
    @Pseudo
    @Mixin(targets = "com.tacz.guns.client.model.BedrockAttachmentModel", remap = false)
    abstract static class Sight {
        @Inject(method = {"renderSight", "renderSightAccelerated"}, at = @At("HEAD"), require = 0)
        private void arglasses$collimator(CallbackInfo callback) {
            if (TaczOpticGeometry.ads()) OpticHud.observe(new View(Mode.SMALL_OPTIC, null, null, true));
        }
    }

    @Pseudo
    @Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeLensRenderer", remap = false)
    abstract static class Lens {
        @Inject(method = "capture", at = @At("HEAD"), require = 0)
        private static void arglasses$lens(float x, float y, float radius, int stencil, @Coerce Object config,
                                           Consumer<VertexConsumer> ocular, Consumer<?> reticle,
                                           CallbackInfoReturnable<Boolean> callback) {
            TaczOpticGeometry.observe(x, y, radius, ocular);
        }
    }

}
