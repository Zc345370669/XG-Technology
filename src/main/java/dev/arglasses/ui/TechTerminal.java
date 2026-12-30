package dev.arglasses.ui;

import dev.arglasses.core.smart.PlayerTech;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.ui.window.HologramChrome;
import dev.arglasses.ui.window.HologramGesture;
import dev.arglasses.core.smart.PlayerTech.Module;
import dev.arglasses.core.smart.PlayerTech.Action;
import dev.arglasses.core.smart.TechConfig;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import java.util.Arrays;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** 沿用 0.20.12 的双列全息卡片和旧模块页的 − / + 按钮形状。科技点数分配由服务端账本校验。 */
public final class TechTerminal extends ConsoleScreen {
    private static final Module[] MODULES = Module.values();
    private final long[] flashed = new long[MODULES.length];
    private final int[] previous = new int[MODULES.length];
    private SpatialPlane plane;
    private Module selected;
    private boolean minimized, expanded;
    private int dragMode;
    private static final int TITLE_HEIGHT = 16;
    private static final int TITLE_TOOLS = 42;
    private double offsetX, offsetY, size;
    private long pending;
    private int result;
    private PlayerTech.State state;

    public TechTerminal() { this(null); }
    public TechTerminal(Module initial) {
        super("smart.arglasses.terminal");
        selected = initial;
        Arrays.fill(previous,-1);
    }

    @Override protected void init() {
        panelWidth = 396;
        panelHeight = 239;
        left = (width-panelWidth)/2;
        top = (height-panelHeight)/2;
        offsetX = FusionConfig.TECH_WINDOW_X.get();
        offsetY = FusionConfig.TECH_WINDOW_Y.get();
        size = FusionConfig.TECH_WINDOW_SCALE.get();
        fitWindow();
        state = PlayerTech.display(minecraft.player);
        PacketDistributor.sendToServer(new PlayerTech.Request(Action.QUERY, -1, 0, false));
    }

    private void fitWindow() {
        float fit = Math.min(expanded?1.25f:(float)size,
                Math.min((width-10f)/panelWidth,(height-10f)/panelHeight));
        float x = HologramChrome.fitCenter((float)(width*(.5+offsetX)),panelWidth*fit*.5f,width,4);
        float y = HologramChrome.fitCenter((float)(height*(.5+offsetY)),panelHeight*fit*.5f,height,4);
        plane = SpatialPlane.create(x,y,0,fit,5,-8,0,570,panelWidth)
                .fit(panelWidth*.5f,panelHeight*.5f,1,width,height,4,new org.joml.Vector2f());
    }

    private void saveWindow() {
        FusionConfig.TECH_WINDOW_X.set(Math.clamp(offsetX,-.5,.5));
        FusionConfig.TECH_WINDOW_Y.set(Math.clamp(offsetY,-.5,.5));
        FusionConfig.TECH_WINDOW_SCALE.set(Math.clamp(size,.55,1.25));
        FusionConfig.CLIENT.save();
    }

    private HologramChrome.Area titleButton(int index) {
        return new HologramChrome.Area(left+panelWidth-TITLE_TOOLS+index*14,top,14,TITLE_HEIGHT);
    }

    SpatialPlane.Point titlePoint(int button) {
        var area=titleButton(button);
        return plane.project(area.x()+7-width*.5f,top+7-height*.5f);
    }

    SpatialPlane.Point dragPoint() {
        return plane.project(left+22-width*.5f,top+7-height*.5f);
    }

    private static final long CYCLE=2650;
    private long calibrated=-CYCLE;
    private dev.arglasses.equipment.GlassesKind calibratedKind;

    // 只中止本地演出。已提交的升级由服务端保留，重新打开时查询实际等级。
    private void interruptSwap(){
        calibrated=-CYCLE;latched=false;before=after=0;updated=null;calibratedKind=null;
    }
    @Override public void removed(){
        interruptSwap();pending=0;super.removed();
    }
    @Override public void tick(){
        super.tick();
        if(updated!=null&&(!equipped()||Equipment.kind(Equipment.worn(minecraft.player))!=calibratedKind
                ||Util.getMillis()-calibrated>=CYCLE))interruptSwap();
    }
    private float yaw=-18,zoom=1;
    private boolean latched;
    private int before,after;
    private Module updated;
    public static void receive(PlayerTech.State state) {
        if (Minecraft.getInstance().screen instanceof TechTerminal screen) {
            // 仅处理服务器实际提交且等级上升的修订，拒绝和回退都不触发升级动画。
            if(screen.state!=null&&screen.state.creative()!=state.creative())screen.interruptSwap();
            if(state.status()==5&&screen.equipped()&&screen.state!=null&&screen.state.creative()==state.creative()&&screen.state.revision()<state.revision()
                    &&Arrays.stream(state.levels()).sum()>Arrays.stream(screen.state.levels()).sum()){
                screen.calibratedKind=Equipment.kind(Equipment.worn(Minecraft.getInstance().player));
                screen.calibrated=Util.getMillis();
                screen.latched=false;
                for(Module mod:MODULES){
                    int i=mod.ordinal();
                    if(state.levels()[i]>screen.state.levels()[i]){
                        screen.updated=mod;screen.before=screen.state.levels()[i];screen.after=state.levels()[i];break;
                    }
                }
                OpticAudio.play("upgrade");
            }
            screen.state = state;
            screen.result = state.status();
            screen.pending = 0;
        }
    }

    private static Component key(String value,Object... args) {
        return OpticText.label("smart.arglasses."+value,args);
    }
    private static int row(int index) { return 26+index/2*41; }
    private static int column(int index) { return 8+(index%2)*194; }
    private int points() { return state == null ? 0 : state.available(); }
    private boolean creative() { return state != null && state.creative(); }
    private boolean equipped() { return minecraft.player!=null && Equipment.canEquip(Equipment.worn(minecraft.player)); }

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial) {
        var pointer = plane.intersect(mouseX,mouseY);
        int px=Math.round(pointer.x()+width*.5f), py=Math.round(pointer.y()+height*.5f);
        float time=(Util.getMillis()-calibrated)/(float)CYCLE;
        // 拆分时隐藏同层的操作文字，避免深度交叠在镜片上。交易请求仍由原按钮和修订号控制。
        if(minimized||!equipped()||!hasAltDown()&&time>=1)
            HologramRenderer.panel(g,HologramRenderer.Space.SAFE_SCREEN,plane,width*.5f,height*.5f,1,null,
                () -> draw(g,px,py));
        if(!minimized&&equipped()&&(hasAltDown()||time<1)){
            boolean inspect=hasAltDown();
            int cx=width/2,cy=height/2,w=Math.min(266,cx-7),h=Math.min(180,cy-5);
            float t=inspect?0:Math.clamp(time,0,1);
            if(!inspect&&!latched&&t>=.79f){latched=true;OpticAudio.play("settle");}
            float sweep=OpticBench.ramp((t-.12f)/.62f);
            float angle=inspect?yaw:-33+62*sweep-18*OpticBench.ramp((t-.77f)/.2f);
            var choice=inspect?selected:updated;
            if(choice==null)choice=Module.SCAN;
            int level=state==null?0:state.levels()[choice.ordinal()];
            var lens=Equipment.worn(minecraft.player);
            g.fillGradient(cx-w,cy-h,cx+w,cy+h,0xfa03111e,0xf0071f31);
            g.fill(cx-w,cy-h,cx-w+2,cy-h+27,0xff70ebff);
            g.fill(cx+w-2,cy+h-27,cx+w,cy+h,0xff70ebff);
            var caption=Component.empty().append(key(choice.id())).append("   /   ")
                .append(key(inspect?"bench.current":"bench.change")).append(inspect?"  "+level:"  "+before+" → "+after);
            g.drawCenteredString(font,OpticText.face(caption),cx,cy-h+10,TEXT);
            g.drawCenteredString(font,OpticText.face(lens.getHoverName()),cx,cy-h+25,0xff99c7de);
            float size=Math.min(w*1.17f,(h-38)*1.53f)*(inspect?zoom:1);
            g.enableScissor(cx-w+3,cy-h+37,cx+w-3,cy+h-37);
            try{ OpticBench.show(g,lens,cx,cy,angle,inspect?24:16+12*sweep,size,t,inspect,0,choice,inspect?level:before,inspect?level:after); }
            finally{g.disableScissor();}
            g.pose().pushPose();
            try{
                g.pose().translate(0,0,540);
                int span=w-22,y=cy-h+42+(int)((h-42)*2*sweep);
                if(!inspect&&t<.77f){
                    int strength=(int)(148*Math.sin(sweep*Math.PI));
                    g.fillGradient(cx-span,y-10,cx+span,y,0x00168ecc,(strength<<24)|0x5edffc);
                    g.fill(cx-span,y,cx+span,y+1,(strength<<24)|0xeeffff);
                }
                if(!inspect){
                    int flash=(int)(108*Math.exp(-Math.pow((t-.807)/.036,2)));
                    g.fillGradient(cx-span,cy-14,cx+span,cy,0x00168ecc,(flash<<24)|0xbef7ff);
                    g.fillGradient(cx-span,cy,cx+span,cy+14,(flash<<24)|0xbef7ff,0x00168ecc);
                }
                String step=inspect||t<.39?"inspect":t<.63?"charge":t<.82?"close":"calibrate";
                g.fill(cx-span,cy+h-36,cx+span,cy+h-35,0xff285169);
                g.fill(cx-span,cy+h-36,cx-span+(int)(span*2*(inspect?1:t)),cy+h-35,0xff79edff);
                g.drawCenteredString(font,key("bench."+step),cx,cy+h-29,0xff83edff);
                g.drawCenteredString(font,key(inspect?"bench.help":creative()?"bench.free":"bench.price"),cx,cy+h-15,TEXT);
            }finally{g.pose().popPose();}
        }
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(hasAltDown()){zoom=Math.clamp(zoom+(float)dy*.08f,.70f,1.24f);return true;}
        return super.mouseScrolled(x,y,dx,dy);
    }

    private void draw(GuiGraphics g,int mouseX,int mouseY) {
        if (minimized) {
            g.fill(left,top,left+panelWidth,top+TITLE_HEIGHT,0xe6123441);
            text(g,title,7,4,TEXT);
            var restore = new HologramChrome.Area(left,top,panelWidth,TITLE_HEIGHT);
            HologramChrome.button(g,font,titleButton(1),"↗",restore.contains(mouseX,mouseY),TEXT);
            return;
        }
        console(g);
        for (int i=0;i<3;i++) {
            var area=titleButton(i);
            HologramChrome.button(g,font,area,i==0?"−":i==1?(expanded?"◈":"□"):"×",area.contains(mouseX,mouseY),TEXT);
        }
        g.drawString(font,"◢",left+panelWidth-11,top+panelHeight-11,MUTED,false);
        HologramRenderer.armorCorners(g,dev.arglasses.projection.HudStyle.Part.TECH,left,top,panelWidth,panelHeight);
        if (state != null) fittedText(g, creative() ? key("tp.creative") :
                key("tp.summary", state.available(), state.total(), state.allocated()), panelWidth-204, 5, 155, TEXT);
        boolean canPurchase = state != null && equipped() && Util.getMillis()>=pending;
        for (var module : MODULES) {
            int index=module.ordinal(), x=column(index), y=row(index);
            int level=PlayerTech.level(minecraft.player,module), max=TechConfig.maximum(module);
            if (previous[index]!=level) {
                if (previous[index]>=0) flashed[index]=Util.getMillis();
                previous[index]=level;
            }
            boolean focus=module==selected;
            HologramRenderer.cavity(g,left+x,top+y,184,38,0,4,2,
                    0x9b112f3c,0x9a2c6c80,focus?0xff89edff:0xff438197,.18f,0);
            fittedText(g,key(module.id()),x+5,y+4,118,TEXT);
            fittedText(g,key("level",level,max),x+5,y+16,45,max>0?TEXT:MUTED);
            boolean upgrade=level<max && (creative() || points()>0) && canPurchase;
            button(g,x+139,y+13,false,level>0 && canPurchase,mouseX,mouseY);
            button(g,x+161,y+13,true,upgrade,mouseX,mouseY);
            var line=level>=max ? key("result.3") : key(creative() ? "tp.next_free" : "tp.next",attribute(module,level),attribute(module,level+1));
            fittedText(g,line,x+5,y+26,126,level<max && !creative() && points()==0?0xffffac77:MUTED);
            float animation=Math.clamp((Util.getMillis()-flashed[index])/360f,0,1);
            if (animation<1) g.fill(left+x+1,top+y+35,left+x+183,top+y+36,((int)((1-animation)*150)<<24)|0x90f9ff);
        }
        Component footer = result == 4 ? key("tp.empty") : result == 5 ? key("tp.updated")
                : result == 6 ? key("tp.occupied") : result != 0 ? key("result."+result) : key("tp.controls");
        if (!equipped()) footer = key("result.1");
        fittedText(g, footer, 8, 212, 230, result == 5 ? 0xff8cffa1 : TEXT);
        labelled(g, "tp.reset", creative() ? 238 : 276, mouseX, mouseY);
        if (creative()) labelled(g, "tp.max", 315, mouseX, mouseY);
    }

    private void labelled(GuiGraphics g, String label, int x, int mx, int my) {
        int y = 208;
        boolean over = hit(mx, my, left+x, top+y, 72, 17);
        HologramRenderer.cavity(g,left+x,top+y,72,17,0,4,2,
                over ? 0xb32b6178 : 0x8a163740,0x8a4e8b9e,0xff438197,.15f,0);
        fittedText(g,key(label),x+4,y+4,64,TEXT);
    }

    private void request(Action action, int module) {
        pending=Util.getMillis()+1000; // 网络确认期间屏蔽重复提交；回复后立即可操作。
        PacketDistributor.sendToServer(new PlayerTech.Request(action,module,state.revision(),state.creative()));
    }

    private void button(GuiGraphics g,int x,int y,boolean plus,boolean enabled,int mx,int my) {
        int px=left+x,py=top+y;
        boolean over=enabled && hit(mx,my,px,py,19,12);
        HologramRenderer.cavity(g,px,py,19,12,0,3.5f,1.25f,over?0xd0266277:0xd0152a39,
                enabled?0xdd327e98:0xb3304351,enabled?0xff5cc6df:0xff304351,over?.5f:0,0);
        g.fill(px+6,py+5,px+13,py+6,enabled?TEXT:MUTED);
        if (plus) g.fill(px+9,py+2,px+10,py+9,enabled?TEXT:MUTED);
    }

    private String attribute(Module module,int level) {
        return module==Module.STORAGE ? Integer.toString(36+(state==null?0:state.legacySlots())+level)
                : String.format(java.util.Locale.ROOT,"+%.2f",TechConfig.bonus(module,level));
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        if(hasAltDown()||Util.getMillis()-calibrated<CYCLE)return true;
        var point=plane.intersect(x,y);
        x=point.x()+width*.5f;
        y=point.y()+height*.5f;
        if (hit(x,y,left,top,panelWidth,TITLE_HEIGHT)) {
            if (minimized) { if (button==0) minimized=false; return true; }
            if (button==1 && x<left+panelWidth-TITLE_TOOLS) {
                offsetX=offsetY=0;
                size=1;
                expanded=false;
                saveWindow();
                fitWindow();
            } else if (button==0) {
                if (titleButton(2).contains(x,y)) onClose();
                else if (titleButton(1).contains(x,y)) { expanded=!expanded; fitWindow(); }
                else if (titleButton(0).contains(x,y)) minimized=true;
                else dragMode=1;
            }
            return true;
        }
        if (minimized || button!=0) return false;
        if (hit(x,y,left+panelWidth-13,top+panelHeight-13,13,13)) { dragMode=2; return true; }
        if (state==null || !equipped() || Util.getMillis()<pending) return false;
        if (hit(x,y,left+(creative()?238:276),top+208,72,17)) { request(Action.RESET,-1); return true; }
        if (creative() && hit(x,y,left+315,top+208,72,17)) { request(Action.MAX_CREATIVE,-1); return true; }
        for (var module : MODULES) {
            int px=left+column(module.ordinal()),py=top+row(module.ordinal());
            if (!hit(x,y,px,py,184,38)) continue;
            result=0;
            if (hit(x,y,px+139,py+13,19,12)) {
                selected=module;
                if (PlayerTech.level(minecraft.player,module)>0) request(Action.DOWNGRADE,module.ordinal());
                return true;
            }
            selected=module;
            if (hit(x,y,px+161,py+13,19,12)) {
                int level=PlayerTech.level(minecraft.player,module);
                if (level < TechConfig.maximum(module) && (creative() || points()>0)) request(Action.UPGRADE,module.ordinal());
            }
            return true;
        }
        return false;
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if(button==0&&hasAltDown()){yaw+=(float)dx*.72f;return true;}
        if (button != 0 || dragMode == 0) return false;
        if (dragMode == 1) {
            offsetX = Math.clamp(offsetX + dx/width,-.5,.5);
            offsetY = Math.clamp(offsetY + dy/height,-.5,.5);
        } else {
            if (expanded) size = 1.25;
            expanded = false;
            size = Math.clamp(size+(dx+dy)/(width+height),.55,1.25);
        }
        fitWindow();
        return true;
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button != 0 || dragMode == 0) return false;
        dragMode = 0;
        offsetX = HologramGesture.snap(offsetX,5d/width);
        offsetY = HologramGesture.snap(offsetY,5d/height);
        saveWindow();
        fitWindow();
        return true;
    }

}
