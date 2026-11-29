package dev.arglasses.compat.mixin;

import dev.arglasses.display.TaczFeedback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 读取 TaCZ 原生击杀计数的真实输入事件。原事件继续交由 TaCZ 发声和同步。 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gui.overlay.KillAmountOverlay", remap = false)
abstract class TaczKillMixin {
    @Inject(method = "markTimestamp", at = @At("TAIL"), require = 0, remap = false)
    private static void arglasses$kill(CallbackInfo callback) { TaczFeedback.kill(); }

    @Inject(method = "resetTimestamp", at = @At("TAIL"), require = 0, remap = false)
    private static void arglasses$reset(CallbackInfo callback) { TaczFeedback.clearKills(); }
}
