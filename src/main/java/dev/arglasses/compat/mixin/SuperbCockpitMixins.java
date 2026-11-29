package dev.arglasses.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.ui.VehicleHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** 对已核对的座舱原生文本单独去重，保留炮管状态、测距、告警及原瞄具。 */
final class SuperbCockpitMixins {
    private static final String TEXT = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I";
    private static final String DECOY = "Lcom/atsuishio/superbwarfare/client/overlay/DecoyOverlayHelper;renderThirdPersonDecoyInfo(Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;Lnet/minecraft/client/gui/GuiGraphics;III)V";

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.overlay.weapon.LandVehicleHud", remap = false)
    abstract static class Land {
        // 发行版 render 的第一个 Component 是车速，第五个是车体百分比。
        @WrapOperation(method = "render", at = @At(value = "INVOKE", target = TEXT, ordinal = 0), require = 0)
        private int arglasses$speed(GuiGraphics gui, Font font, Component text, int x, int y, int color, boolean shadow,
                                    Operation<Integer> host) {
            var player = Minecraft.getInstance().player;
            if (player != null && VehicleHud.duplicateSpeed(gui, player.getVehicle())) return x + font.width(text);
            return host.call(gui, font, text, x, y, color, shadow);
        }

        @WrapOperation(method = "render", at = @At(value = "INVOKE", target = TEXT, ordinal = 4), require = 0)
        private int arglasses$hull(GuiGraphics gui, Font font, Component text, int x, int y, int color, boolean shadow,
                                   Operation<Integer> host) {
            if (VehicleHud.duplicateHull(gui)) return x + font.width(text);
            return host.call(gui, font, text, x, y, color, shadow);
        }

        @WrapOperation(method = "render", at = @At(value = "INVOKE",
                target = DECOY),
                require = 0)
        private void arglasses$separateSmoke(@Coerce Object vehicle, GuiGraphics gui, int x, int y, int color,
                                              Operation<Void> host) {
            boolean moved = VehicleHud.separatesCockpitWarning(gui, vehicle);
            host.call(vehicle, gui, moved ? 9 : x, moved ? 25 : y, color);
        }
    }

    @Pseudo
    @Mixin(targets = "com.atsuishio.superbwarfare.client.overlay.weapon.AircraftHud", remap = false)
    abstract static class Aircraft {
        @WrapOperation(method = "render", at = @At(value = "INVOKE", target = DECOY), require = 0)
        private void arglasses$separateFlare(@Coerce Object vehicle, GuiGraphics gui, int x, int y, int color,
                                              Operation<Void> host) {
            if (!VehicleHud.separatesCockpitWarning(gui, vehicle)) {
                host.call(vehicle, gui, x, y, color);
                return;
            }
            // 以飞行瞄具为局部坐标，给左栏和右侧机械鸟投影留出空间。
            gui.pose().pushPose();
            try {
                gui.pose().translate(-94, -83, 0);
                gui.pose().scale(.82f, .82f, 1);
                host.call(vehicle, gui, 0, 0, color);
            } finally {
                gui.pose().popPose();
            }
        }

        // 座舱和外部视角各有一条弹药文字。只在本帧该武器的全息栏已显示时省去这两条。
        @WrapOperation(method = "render", at = {
                @At(value = "INVOKE", target = TEXT, ordinal = 0),
                @At(value = "INVOKE", target = TEXT, ordinal = 9)
        }, require = 0)
        private int arglasses$airAmmo(GuiGraphics gui, Font font, Component text, int x, int y, int color,
                                      boolean shadow, Operation<Integer> host) {
            var player = Minecraft.getInstance().player;
            if (player != null && VehicleHud.consumeAimAmmo(gui, player.getVehicle())) return x + font.width(text);
            return host.call(gui, font, text, x, y, color, shadow);
        }
    }
}
