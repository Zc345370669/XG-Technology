package dev.arglasses.ui;

import dev.arglasses.vehicle.TakeoverSettings;
import dev.arglasses.vehicle.TakeoverSettings.Toggle;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 鼠标可点击或拖到左右挡位，键盘激活相同行为。安全约束固定为开启。 */
final class TakeoverScreen extends ConsoleScreen {
    private final Screen parent;
    private final dev.arglasses.projection.ProjectionSettings draft;

    TakeoverScreen(Screen parent,dev.arglasses.projection.ProjectionSettings draft) {
        super("vehicle.arglasses.settings");this.parent=parent;this.draft=draft;
    }

    @Override protected void init(){
        super.init();
        Toggle[] all=Toggle.values();
        int column=panelWidth/2;
        for(int i=0;i<all.length;i++){
            int x=left+6+(i/5)*column,y=top+26+(i%5)*26;
            addRenderableWidget(new ToggleWidget(x,y,column-12,20,all[i]));
        }
        int y=top+panelHeight-24;
        addRenderableWidget(Button.builder(Component.translatable("takeover.arglasses.diagnostics"),
                button->minecraft.setScreen(new TakeoverDiagnostics(this, ClientEvents.takeoverDiagnostics())))
                .bounds(left+7,y-21,Math.min(panelWidth/2-10,148),18).build());
        addRenderableWidget(Button.builder(Component.translatable("takeover.arglasses.restore"),
                button->draft.restoreBasicHud()).bounds(left+panelWidth/2+2,y-21,panelWidth/2-10,18).build());
        addRenderableWidget(Button.builder(VehicleHud.key("edit"),b->minecraft.setScreen(new VehicleEditor(this,draft)))
                .bounds(left+7,y,Math.min(126,panelWidth/2-10),19).build());
        addRenderableWidget(Button.builder(Component.translatable("layout.arglasses.save"),b->{
            if(ClientEvents.saveProjection(draft))onClose();
        }).bounds(left+panelWidth-86,y,78,19).build());
    }

    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){console(g);}
    @Override public void onClose(){minecraft.setScreen(parent);}

    private final class ToggleWidget extends AbstractWidget {
        private final Toggle key;
        private float previous;
        private long updated;
        ToggleWidget(int x,int y,int w,int h,Toggle key){
            super(x,y,w,h,VehicleHud.key("toggle."+TakeoverSettings.id(key)));
            this.key=key;
            previous=draft.takeover.enabled(key)?1:0;
        }
        private void change(boolean value){
            if(value==draft.takeover.enabled(key) || TakeoverSettings.locked(key))return;
            previous=progress();updated=Util.getMillis();draft.takeover.flip(key);
        }
        @Override public void onClick(double x,double y){change(!draft.takeover.enabled(key));}
        @Override protected void onDrag(double x,double y,double dx,double dy){change(x>=getX()+width-21);}
        @Override public boolean keyPressed(int keycode,int scan,int modifiers){
            if(keycode!=org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && keycode!=org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE)return false;
            change(!draft.takeover.enabled(key));return true;
        }
        private float progress(){
            float t=Math.clamp((Util.getMillis()-updated)/160f,0,1);
            return previous+((draft.takeover.enabled(key)?1:0)-previous)*t*t*(3-2*t);
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial){
            int x=getX(),y=getY(),right=x+width;
            boolean on=draft.takeover.enabled(key);
            g.fill(x,y,right,y+height,isHoveredOrFocused()?0x90477d91:0x78324c65);
            fittedText(g,getMessage(),x-left+4,y-top+6,width-52,TEXT);
            g.fill(right-44,y+3,right-3,y+17,on?0xcd1c687f:0xcd203443);
            int cursor=right-43+Math.round(progress()*19);
            g.fill(cursor,y+4,cursor+20,y+16,on?0xff5fe4e9:0xff49677b);
            g.drawCenteredString(font,on?"ON":"OFF",right-23,y+6,0xffffffff);
            if(TakeoverSettings.locked(key))g.fill(right-2,y+3,right-1,y+17,0xff7de5a1);
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput output){defaultButtonNarrationText(output);}
    }
}
