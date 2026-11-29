package dev.arglasses.client.camera;

import dev.arglasses.compat.entity.EntityRelations.Relation;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.config.IdentificationConfig;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class IdentificationScreen extends Screen {
    private final Screen parent;
    private int page,panelX,panelWidth,rowHeight;
    private long previewStarted=System.nanoTime();
    private Relation preview=Relation.HOSTILE;

    public IdentificationScreen(Screen parent) { super(text("title")); this.parent=parent; }
    static Component text(String key) { return Component.translatable("identification.arglasses."+key); }

    @Override protected void init() {
        panelWidth=Math.min(600,width-18);
        panelX=(width-panelWidth)/2;
        rowHeight=Math.clamp((height-108)/7,11,20);
        int columns=(panelWidth-4)/3;
        tab("rules",0,columns);
        tab("appearance",1,columns);
        tab("palette",2,columns);
        switch(page) {
            case 0 -> {
                toggle("enabled",0,IdentificationConfig.ENABLED);
                toggle("hostile",1,IdentificationConfig.HOSTILE);
                toggle("scan",2,IdentificationConfig.SCAN);
                toggle("friendly",3,IdentificationConfig.FRIEND);
                toggle("alert",4,IdentificationConfig.ALERT);
                toggle("neutral",5,IdentificationConfig.NEUTRAL);
                toggle("distance",6,IdentificationConfig.DISTANCE);
                toggle("occlusion",7,IdentificationConfig.DETAIL_OCCLUSION);
                slider("range",8,IdentificationConfig.RANGE::get,d -> IdentificationConfig.RANGE.set((int)Math.round(d)),12,64,true);
                slider("limit",9,IdentificationConfig.MAX::get,d -> IdentificationConfig.MAX.set((int)Math.round(d)),1,24,true);
                decimal("total",10,IdentificationConfig.TOTAL,.3,3);
                decimal("cache",11,IdentificationConfig.CACHE,.5,8);
            }
            case 1 -> {
                decimal("scan_share",0,IdentificationConfig.SCAN_FRACTION,.12,.72);
                decimal("alert_share",1,IdentificationConfig.ALERT_FRACTION,.12,.72);
                decimal("alpha",2,IdentificationConfig.ALPHA,.15,1);
                decimal("stroke",3,IdentificationConfig.WIDTH,.5,3);
                decimal("corner",4,IdentificationConfig.CORNERS,.15,.46);
                decimal("fade",5,IdentificationConfig.FADE,.12,1.8);
                decimal("min",6,IdentificationConfig.MIN,3,20);
                decimal("max",7,IdentificationConfig.MAX_SIZE,20,144);
                decimal("pulse",8,IdentificationConfig.PULSE,0,1);
                decimal("highlight",9,IdentificationConfig.HIGHLIGHT,0,1);
            }
            case 2 -> {
                color("scan",0,IdentificationConfig.SCAN_COLOR);
                color("alert",1,IdentificationConfig.ALERT_COLOR);
                color("hostile",2,IdentificationConfig.HOSTILE_COLOR);
                color("friendly",3,IdentificationConfig.FRIEND_COLOR);
                color("neutral",4,IdentificationConfig.NEUTRAL_COLOR);
            }
            default -> throw new IllegalStateException("Unknown identification page");
        }
        button(Component.translatable("layout.arglasses.reset"),panelX,height-23,columns,() -> {
            for (var value:IdentificationConfig.values()) IdentificationConfig.reset(value);
            previewStarted=System.nanoTime();
            rebuildWidgets();
        });
        button(text("preview"),panelX+columns+2,height-23,columns,() -> {
            preview=switch(preview) {
                case HOSTILE -> Relation.FRIEND;
                case FRIEND -> Relation.NEUTRAL;
                case NEUTRAL -> Relation.UNKNOWN;
                default -> Relation.HOSTILE;
            };
            previewStarted=System.nanoTime();
        });
        button(Component.translatable("gui.done"),panelX+2*(columns+2),height-23,columns,this::onClose);
    }

    private void tab(String title,int index,int width) {
        var b=Button.builder(text(title),ignored -> { page=index; rebuildWidgets(); })
                .bounds(panelX+(width+2)*index,23,width,16).build();
        b.active=page!=index;
        addRenderableWidget(b);
    }
    private int x(int i) { return panelX+i%2*(panelWidth/2+1); }
    private int y(int i) { return 44+i/2*rowHeight; }
    private int widgetWidth() { return panelWidth/2-1; }
    private void button(Component title,int x,int y,int w,Runnable click) {
        addRenderableWidget(Button.builder(title,b -> click.run()).bounds(x,y,w,18).build());
    }
    private void toggle(String title,int i,ModConfigSpec.BooleanValue setting) {
        addRenderableWidget(Button.builder(label(title,setting.get()),b -> {
            setting.set(!setting.get());
            b.setMessage(label(title,setting.get()));
        }).bounds(x(i),y(i),widgetWidth(),rowHeight-1).build());
    }
    private static Component label(String key,boolean enabled) {
        return text(key).copy().append(" · ").append(Component.translatable(enabled?"options.on":"options.off"));
    }
    private void decimal(String title,int i,ModConfigSpec.DoubleValue setting,double min,double max) {
        slider(title,i,setting::get,n -> setting.set(Math.clamp(Math.round(n*100)/100d,min,max)),min,max,false);
    }
    private void slider(String title,int i,DoubleSupplier get,DoubleConsumer set,double min,double max,boolean integer) {
        addRenderableWidget(new AbstractSliderButton(x(i),y(i),widgetWidth(),rowHeight-1,
                text(title).copy().append(format(get.getAsDouble(),integer)),(get.getAsDouble()-min)/(max-min)) {
            @Override protected void updateMessage() { setMessage(text(title).copy().append(format(get.getAsDouble(),integer))); }
            @Override protected void applyValue() { set.accept(min+value*(max-min)); }
        });
    }
    private static String format(double d,boolean integer) {
        return integer?" · "+Math.round(d):String.format(Locale.ROOT," · %.2f",d);
    }
    private void color(String title,int i,ModConfigSpec.ConfigValue<String> setting) {
        int w=widgetWidth();
        var edit=new EditBox(font,x(i)+w/2,y(i),w/2,rowHeight-1,text(title));
        edit.setMaxLength(17);
        edit.setValue(setting.get());
        edit.setResponder(value -> {
            int rgb=IdentificationConfig.parse(value);
            edit.setTextColor(rgb<0?0xffff9f91:0xffe1f8ff);
            if (rgb>=0) setting.set(String.format(Locale.ROOT,"#%06X",rgb));
        });
        addRenderableWidget(edit);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) { g.fill(0,0,width,height,0xf20a1721); }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        super.render(g,mx,my,partial);
        g.drawCenteredString(font,title,width/2,8,0xffb4eaf5);
        if (page==2) {
            var keys=new String[]{"scan","alert","hostile","friendly","neutral"};
            for (int i=0;i<keys.length;i++) g.drawString(font,text(keys[i]),x(i)+4,y(i)+2,0xffc9e8ef,false);
            g.drawString(font,text("color_hint"),panelX,44+3*rowHeight+2,0xff97c6d0,false);
        }
        int top=Math.max(48+rowHeight*(page==0?6:page==1?5:4),height-90);
        int h=height-30-top;
        if (h>=22) {
            int x=width/2;
            g.fill(x-50,top,x+50,top+h,0xff142e3c);
            g.fill(x-7,top+h/2-7,x+7,top+h/2+7,0xff49737f);
            if(IdentificationConfig.ENABLED.get())
                HeadDetection.preview(g,x-50,top,100,h,System.nanoTime()-previewStarted,preview);
            g.drawString(font,text(preview.name().toLowerCase(Locale.ROOT)),x+58,top+5,0xffb2dce5,false);
        }
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { FusionConfig.CLIENT.save(); minecraft.setScreen(parent); }
}
