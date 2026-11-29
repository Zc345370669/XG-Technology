package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.arglasses.ui.SuperbHudTheme;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 宿主层保留数据和判定，着色注入限制在已知的主屏绘制范围。 */
public final class SuperbHudThemeMixins {
    private SuperbHudThemeMixins() {}

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.overlay.CommonOverlay", remap = false)
    public abstract static class Overlay {
        @Shadow public abstract ResourceLocation getID();

        @WrapMethod(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", remap = false)
        private void arglasses$theme(GuiGraphics graphics, DeltaTracker delta, Operation<Void> host) {
            SuperbHudTheme.render(getID(), graphics, () -> host.call(graphics, delta));
        }
    }

    @Mixin(GuiGraphics.class)
    public abstract static class Graphics {
        @ModifyVariable(method = {
                "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I",
                "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I",
                "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I"
        }, at = @At("HEAD"), argsOnly = true, ordinal = 2)
        private int arglasses$text(int color) {
            return SuperbHudTheme.text((GuiGraphics)(Object)this, color);
        }
        @ModifyVariable(method = {
                "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;FFIZ)I",
                "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;FFIZ)I"
        }, at = @At("HEAD"), argsOnly = true, ordinal = 0)
        private int arglasses$floatText(int color) {
            return SuperbHudTheme.text((GuiGraphics)(Object)this, color);
        }
    }

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.RenderHelper", remap = false)
    public abstract static class Textures {
        @ModifyVariable(method = {
                "preciseBlitWithColor(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFI)V",
                "preciseBlitWithColor(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFFI)V"
        }, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
        private static int arglasses$texture(int color, GuiGraphics graphics) {
            return SuperbHudTheme.text(graphics, color);
        }
    }
}
