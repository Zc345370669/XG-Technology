package dev.arglasses.client.camera;

import dev.arglasses.ARGlasses;
import dev.arglasses.integration.connection.CameraContacts;
import dev.arglasses.reconbird.client.MapSettingsScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value=ARGlasses.ID,dist=Dist.CLIENT)
public final class TechnologyClient {
    public TechnologyClient(ModContainer mod) {
        mod.registerExtensionPoint(IConfigScreenFactory.class,(IConfigScreenFactory) Options::new);
        CameraContacts.bindClient(HeadDetection::accept);
    }

    private static final class Options extends Screen {
        private final ModContainer mod;
        private final Screen parent;
        Options(ModContainer mod,Screen parent) {
            super(Component.translatable("mod.arglasses.name"));
            this.mod=mod;
            this.parent=parent;
        }

        @Override protected void init() {
            int x=width/2-112,y=Math.max(58,height/3);
            addRenderableWidget(Button.builder(IdentificationScreen.text("title"),b -> minecraft.setScreen(new IdentificationScreen(this)))
                    .bounds(x,y,224,20).build());
            addRenderableWidget(Button.builder(Component.translatable("map.arglasses.settings"),b -> minecraft.setScreen(new MapSettingsScreen(this)))
                    .bounds(x,y+25,224,20).build());
            addRenderableWidget(Button.builder(IdentificationScreen.text("all"),b -> minecraft.setScreen(new ConfigurationScreen(mod,this)))
                    .bounds(x,y+50,224,20).build());
            addRenderableWidget(Button.builder(Component.translatable("smart.arglasses.settings"),b -> minecraft.setScreen(dev.arglasses.ui.SmartScreens.settings(this)))
                    .bounds(x,y+75,224,20).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.done"),b -> onClose()).bounds(x,height-25,224,20).build());
        }

        @Override public void render(GuiGraphics g,int x,int y,float partial) {
            super.render(g,x,y,partial);
            g.blit(ARGlasses.id("textures/gui/branding/technology_64.png"),width/2-16,12,32,32,0,0,64,64,64,64);
            g.drawCenteredString(font,title,width/2,48,0xffa8ecf6);
        }

        @Override public boolean isPauseScreen() { return false; }
        @Override public void onClose() { minecraft.setScreen(parent); }
    }
}
