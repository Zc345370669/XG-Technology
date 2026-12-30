package dev.arglasses.client.mixin;

import dev.arglasses.reconbird.client.BirdCameraView;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 仅当机械鸟持有全屏时消费 Esc，其他界面保留原版处理。 */
@Mixin(KeyboardHandler.class)
abstract class BirdEscape {
    @Inject(method="keyPress",at=@At("HEAD"),cancellable=true)
    private void arglasses$reconEscape(long window,int key,int scan,int action,int mods,CallbackInfo ci) {
        var mc=Minecraft.getInstance();
        if (window==mc.getWindow().getWindow() && key==GLFW.GLFW_KEY_ESCAPE && action==GLFW.GLFW_PRESS
                && (dev.arglasses.arsenal.client.ArsenalClient.cancelSelection() || BirdCameraView.exitWithEscape(mc))) ci.cancel();
    }
}
