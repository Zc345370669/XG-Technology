package dev.arglasses.ui;

import dev.arglasses.vehicle.TakeoverSettings;
import dev.arglasses.vehicle.VehicleReading;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** 各车型独立编辑。示例快照只有此编辑器创建，正式游戏只走适配器链。 */
final class VehicleEditor extends ConsoleScreen {
    private static final VehicleReading.Kind[] KINDS={VehicleReading.Kind.GROUND,VehicleReading.Kind.PLANE,
            VehicleReading.Kind.HELICOPTER,VehicleReading.Kind.SHIP};
    private static final String[] LABELS={"x","y","scale","alpha","color","glow","depth","spacing","walls","speed"};
    private static final float[] DELTA={4,4,.05f,.05f,0,.05f,1,.1f,.1f,.15f};
    private final Screen parent;
    private final dev.arglasses.projection.ProjectionSettings draft;
    private int kind,scene;

    VehicleEditor(Screen parent,dev.arglasses.projection.ProjectionSettings draft){
        super("vehicle.arglasses.edit");this.parent=parent;this.draft=draft;
    }

    private VehicleReading.Kind kind(){return KINDS[kind];}
    private TakeoverSettings.Style style(){return draft.takeover.style(kind());}
    private void style(TakeoverSettings.Style next){draft.takeover.style(kind(),next);}
    @Override protected void init(){
        super.init();
        int controls=Math.min(158,panelWidth/2-12), x=left+6, w=controls, y=top+21;
        add(x,y,w,VehicleHud.key("kind."+TakeoverSettings.id(kind())),b->{
            kind=(kind+1)%KINDS.length;clearWidgets();init();
        });
        add(x,y+17,w,VehicleHud.key("scene."+scene),b->{
            scene=(scene+1)%5;b.setMessage(VehicleHud.key("scene."+scene));
        });
        for(int i=0;i<LABELS.length;i++){
            final int index=i;
            int at=y+37+14*i;
            if(i==4){
                var field=new EditBox(font,x+w-51,at,49,13,VehicleHud.key("property.color"));
                field.setMaxLength(6);field.setFilter(s->s.matches("[0-9A-Fa-f]{0,6}"));
                field.setValue(String.format(Locale.ROOT,"%06X",style().color()));
                field.setResponder(s->{if(s.length()==6)style(style().changed(index,Integer.parseInt(s,16)));});
                addRenderableWidget(field);
                continue;
            }
            add(x+w-30,at,14,Component.literal("−"),b->style(style().changed(index,style().values()[index]-DELTA[index])));
            add(x+w-14,at,14,Component.literal("+"),b->style(style().changed(index,style().values()[index]+DELTA[index])));
        }
        int right=left+controls+16, column=panelWidth-controls-23;
        for(var section:TakeoverSettings.Section.values()){
            add(right,top+110+18*section.ordinal(),column,sectionLabel(section),b->{
                style(style().show(section));b.setMessage(sectionLabel(section));
            });
        }
        add(right,top+166,Math.min(72,column),VehicleHud.key("default"),b->{style(TakeoverSettings.DEFAULT);clearWidgets();init();});
        add(left+panelWidth-77,top+panelHeight-23,70,Component.translatable("layout.arglasses.save"),
                b->{if(ClientEvents.saveProjection(draft))onClose();});
    }
    private Component sectionLabel(TakeoverSettings.Section section){
        return VehicleHud.key("section."+TakeoverSettings.id(section)).copy().append(style().shows(section)?"  ON":"  OFF");
    }
    private void add(int x,int y,int w,Component text,Button.OnPress click){
        addRenderableWidget(new HologramButton(x,y,w,13,text,click));
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){
        console(g);
        int controls=Math.min(158,panelWidth/2-12);
        var s=style();var values=s.values();
        for(int i=0;i<LABELS.length;i++){
            int at=60+14*i;
            fittedText(g,VehicleHud.key("property."+LABELS[i]),7,at,controls/2,MUTED);
            if(i!=4)fittedText(g,Component.literal(String.format(Locale.ROOT,"%.2f",values[i])),controls-67,at,35,TEXT);
        }
        int room=panelWidth-controls-23;
        float fit=Math.min(.72f,room/260f)*s.scale();
        VehicleHud.preview(g,left+controls+16+Math.clamp(s.x(),-25,25)*fit,top+35+Math.clamp(s.y(),-20,20)*fit,fit,sample(),s);
    }
    private VehicleReading sample(){
        var k=kind();
        String model=k==VehicleReading.Kind.GROUND&&scene==1?"apc":TakeoverSettings.id(k);
        var main=new VehicleReading.Weapon(VehicleHud.key("demo.primary"),scene==2?0:8,12,25,scene==3?8:0,
                false,"SEMI",null);
        var secondary=new VehicleReading.Weapon(VehicleHud.key("demo.secondary"),64,120,240,0,false,"AUTO",null);
        boolean air=k==VehicleReading.Kind.PLANE||k==VehicleReading.Kind.HELICOPTER;
        return new VehicleReading(k,VehicleReading.Role.DRIVER,VehicleHud.key("demo."+model),0,scene==1?1:0,
                scene==4?22:90,100,air?45:10,air?102:63,air?-3:0,9,275,air?8:0,air?12f:null,
                air?null:43f,null,null,List.of(main,secondary),false);
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
}
