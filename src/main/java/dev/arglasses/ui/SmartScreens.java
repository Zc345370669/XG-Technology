package dev.arglasses.ui;

import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.smart.SmartSettings;
import dev.arglasses.storage.SmartInventory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.PacketDistributor;

public final class SmartScreens {
    private SmartScreens() {}
    public static Screen settings(Screen parent) {return new Settings(parent);}
    public static Screen history(Screen parent) {return new History(parent);}

    private static final class Settings extends ConsoleScreen {
        private final Screen parent;
        Settings(Screen parent) {super("smart.arglasses.settings");this.parent=parent;}
        @Override protected void init() {
            super.init();
            int width=(panelWidth-22)/2;
            addRenderableWidget(Button.builder(mode(),button -> {
                var modes=SmartSettings.Mode.values();
                SmartSettings.MODE.set(modes[(SmartSettings.MODE.get().ordinal()+1)%modes.length]);
                button.setMessage(mode());FusionConfig.CLIENT.save();
            }).bounds(left+8,top+23,panelWidth-16,18).build());
            var switches=new ModConfigSpec.BooleanValue[]{SmartSettings.ENABLED,SmartSettings.SCENES,SmartSettings.AUTO_HUD,SmartSettings.AVOID,
                    SmartSettings.PICKUP,SmartSettings.REFILL,SmartSettings.NOTICES,SmartSettings.THREATS,SmartSettings.POPUP};
            var keys=new String[]{"enabled","scenes","auto_hud","avoid","pickup","refill","notices","visible_threats","popup"};
            for(int i=0;i<switches.length;i++) {
                var setting=switches[i];String key=keys[i];
                addRenderableWidget(Button.builder(label(key,setting.get()),button -> {
                    setting.set(!setting.get());button.setMessage(label(key,setting.get()));FusionConfig.CLIENT.save();
                }).bounds(left+8+(i%2)*(width+6),top+45+(i/2)*20,width,18).build());
            }
            addRenderableWidget(Button.builder(Component.translatable("gui.done"),button -> onClose())
                    .bounds(left+8,top+panelHeight-24,panelWidth-16,18).build());
        }
        private Component mode() {return SmartCore.key("mode."+SmartSettings.MODE.get().name().toLowerCase(java.util.Locale.ROOT));}
        private Component label(String name,boolean enabled) {
            return SmartCore.key(name).copy().append(" · ").append(Component.translatable(enabled?"options.on":"options.off"));
        }
        @Override public void render(GuiGraphics g,int x,int y,float partial) {
            console(g);super.render(g,x,y,partial);
        }
        @Override public void renderBackground(GuiGraphics g,int x,int y,float partial) {}
        @Override public void onClose() {minecraft.setScreen(parent);}
    }

    private static final class History extends ConsoleScreen {
        private final Screen parent;
        private int offset;
        History(Screen parent) {super("smart.arglasses.notices");this.parent=parent;}
        @Override protected void init() {
            super.init();
            addRenderableWidget(Button.builder(SmartCore.key("clear_notices"),b -> SmartCore.clearOrdinary())
                    .bounds(left+8,top+panelHeight-24,(panelWidth-22)/2,18).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.done"),b -> onClose())
                    .bounds(left+panelWidth/2+2,top+panelHeight-24,(panelWidth-22)/2,18).build());
        }
        @Override public void render(GuiGraphics g,int x,int y,float partial) {
            console(g);super.render(g,x,y,partial);
            var history=SmartCore.history();
            if(history.isEmpty()) text(g,SmartCore.key("no_notices"),9,25,MUTED);
            offset=Math.clamp(offset,0,Math.max(0,history.size()-1));
            for(int i=offset;i<history.size() && i-offset<(panelHeight-52)/15;i++) {
                var notice=history.get(i);
                long seconds=Math.max(0,(net.minecraft.Util.getMillis()-notice.time())/1000);
                fittedText(g,Component.literal(seconds+"s  ").append(notice.text()).append(notice.repeats()>1?" ×"+notice.repeats():""),9,24+(i-offset)*15,panelWidth-18,SmartCore.color(notice.priority()));
            }
        }
        @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
            offset=Math.clamp(offset-(int)Math.signum(vertical),0,Math.max(0,SmartCore.history().size()-1));
            return true;
        }
        @Override public void renderBackground(GuiGraphics g,int x,int y,float partial) {}
        @Override public void onClose() {minecraft.setScreen(parent);}
    }

    static void bagCommand(int mode,int order) {PacketDistributor.sendToServer(new SmartInventory.Request(mode,order));}
}
