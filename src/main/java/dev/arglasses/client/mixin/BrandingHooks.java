package dev.arglasses.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.TechnologyTab;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.gui.widget.ModListWidget;
import net.neoforged.neoforgespi.language.IModInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 只替换本模组名称与现有科技标签图标。 */
public final class BrandingHooks {
    private BrandingHooks() {}

    @Mixin(value=ModListScreen.class, remap=false)
    public static final class ModDetails {
        @Shadow private int listWidth;

        @Inject(method="init",at=@At("HEAD"))
        private void xgMakeRoomForBadge(CallbackInfo callback) {
            // NeoForge clamps the list to the current GUI width after measuring the entries.
            listWidth=Math.max(132,listWidth);
        }

        @WrapOperation(method={"init","updateCache"}, at=@At(value="INVOKE",
                target="Lnet/neoforged/neoforgespi/language/IModInfo;getDisplayName()Ljava/lang/String;"))
        private String xgLocalized(IModInfo info, Operation<String> original) {
            return ARGlasses.ID.equals(info.getModId())
                    ? Component.translatable("mod.arglasses.name").getString() : original.call(info);
        }
    }

    @Mixin(value=ModListWidget.ModEntry.class,remap=false)
    public static final class ModRow {
        @Shadow @Final private ModContainer container;

        @Inject(method="render",at=@At("TAIL"))
        private void xgBadge(GuiGraphics g,int index,int top,int left,int width,int height,int mouseX,int mouseY,
                             boolean hover,float partial,CallbackInfo callback) {
            if (!ARGlasses.ID.equals(container.getModId())) return;
            int size=14;
            g.blit(ARGlasses.id("textures/gui/branding/technology_64.png"),left+width-27,top+(height-size)/2,
                    size,size,0,0,64,64,64,64);
        }

        @WrapOperation(method={"render","getNarration"}, at=@At(value="INVOKE",
                target="Lnet/neoforged/neoforgespi/language/IModInfo;getDisplayName()Ljava/lang/String;"))
        private String xgLocalized(IModInfo info, Operation<String> original) {
            return ARGlasses.ID.equals(info.getModId())
                    ? Component.translatable("mod.arglasses.name").getString() : original.call(info);
        }
    }

    @Mixin(CreativeModeInventoryScreen.class)
    public static final class CreativeIcon {
        @WrapOperation(method="renderTabButton", at=@At(value="INVOKE",
                target="Lnet/minecraft/client/gui/GuiGraphics;renderItem(Lnet/minecraft/world/item/ItemStack;II)V"))
        private void xgIcon(GuiGraphics graphics,ItemStack icon,int x,int y,Operation<Void> original,
                            @Local(argsOnly=true) CreativeModeTab tab) {
            if (TechnologyTab.isTechnology(tab))
                graphics.blit(ARGlasses.id("textures/gui/branding/technology_64.png"),x,y,16,16,0,0,64,64,64,64);
            else original.call(graphics,icon,x,y);
        }
    }
}
