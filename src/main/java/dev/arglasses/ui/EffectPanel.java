package dev.arglasses.ui;

import dev.arglasses.display.HudSpace;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;

/** 状态列表每游戏刻采集一次，普通 HUD 和背包使用同一套图标、计时与折叠规则。 */
public final class EffectPanel {
    private static LocalPlayer owner;
    private static int tick=-1, metricsTick=-1, neededWidth=19;
    private static net.minecraft.client.gui.Font measuredFont;
    private static net.minecraft.locale.Language measuredLanguage;
    private static List<MobEffectInstance> shown=List.of();
    private static final LinkedHashMap<Holder<MobEffect>,Icon> ICONS=new LinkedHashMap<>();
    private static final int CELL_HEIGHT=37;
    static final int FRAME_TOP=6, FRAME_HEIGHT=21, ICON_TOP=10, ICON_SIZE=15, CLOCK_TOP=29;
    record Grid(int columns, int rows, int cellWidth) {
        int width() { return columns * cellWidth; }
        int height() { return rows * CELL_HEIGHT; }
        int slots() { return columns * rows; }
    }
    private static final class Icon {
        MobEffectInstance effect;
        float alpha;
        int order;
        int previousOrder=-1;
        float enter;
        int lastSecond = Integer.MIN_VALUE;
        String timer = "";
        String level = "";
        boolean active;
        long last;
    }
    private static final int ROW=16;

    private EffectPanel() {}

    static void reset() {
        owner=null;
        tick=metricsTick=-1;
        shown=List.of();
        ICONS.clear();
    }

    private static List<MobEffectInstance> rows(Minecraft mc) {
        if (mc.player==null) return List.of();
        if (mc.player!=owner) reset();
        owner=mc.player;
        if (tick!=owner.tickCount) {
            tick=owner.tickCount;
            var next=new ArrayList<MobEffectInstance>();
            for (var effect:owner.getActiveEffects()) if(effect.showIcon()) next.add(effect);
            next.sort(Comparator.<MobEffectInstance>comparingInt(e -> harmful(e)?0:1)
                    .thenComparing(MobEffectInstance::getDescriptionId));
            for (var icon:ICONS.values()) icon.active=false;
            for (int i=0;i<next.size();i++) {
                var effect=next.get(i);
                var icon=ICONS.computeIfAbsent(effect.getEffect(),k->new Icon());
                icon.effect=effect;
                icon.order=i;
                icon.level=EffectGlyphs.level(effect.getAmplifier());
                int second=effect.isInfiniteDuration() ? -1 : (int)((effect.getDuration()+19L)/20);
                if(second!=icon.lastSecond) {
                    icon.lastSecond=second;
                    icon.timer=duration(effect);
                }
                icon.active=true;
            }
            shown=List.copyOf(next);
        }
        return shown;
    }

    public static boolean present(Minecraft mc) { return !rows(mc).isEmpty(); }

    private static int count(int total,int height) {
        int capacity=Math.max(1,(height-17)/ROW);
        if(!ClientEvents.projection().expandEffects) capacity=Math.min(3,capacity);
        return Math.min(total,capacity);
    }

    static boolean hudPresent(Minecraft mc) {
        return present(mc) || !ICONS.isEmpty() && ClientEvents.projection().motionProfile.multiplier>0;
    }

    private static int baseline(int height) {
        if (ClientEvents.layout().legacyVitals().contains(LayoutSettings.Element.EFFECTS)) return height-30;
        return PlayerHologram.stackTop(height,ClientEvents.projection().vitalsGap)-4;
    }

    /** 区域按实际文本宽度测量。画幅不足时压缩单元文字，四条属性的位置不动。 */
    private static Grid grid(Minecraft mc,List<MobEffectInstance> list,int width,int above,float scale) {
        int widest=19;
        for (var effect:list) {
            widest=Math.max(widest,mc.font.width(duration(effect)));
            widest=Math.max(widest,mc.font.width(EffectGlyphs.level(effect.getAmplifier())));
        }
        return grid(list.size(),widest,width,above,scale);
    }

    /** 同一游戏刻内由 HUD 与避让逻辑共享宽度，消失中的旧格仍保留空间。 */
    private static Grid liveGrid(Minecraft mc,int width,int above,float scale) {
        var language=net.minecraft.locale.Language.getInstance();
        if(metricsTick!=tick || measuredFont!=mc.font || measuredLanguage!=language) {
            neededWidth=19;
            for (var icon:ICONS.values())
                neededWidth=Math.max(neededWidth,Math.max(mc.font.width(icon.timer),mc.font.width(icon.level)));
            metricsTick=tick;
            measuredFont=mc.font;
            measuredLanguage=language;
        }
        int total=shown.size();
        for (var icon:ICONS.values()) if (icon.alpha>.014f) total=Math.max(total,icon.previousOrder+1);
        return grid(total,neededWidth,width,above,scale);
    }

    static Grid grid(int count,int widest,int width,int above,float scale) {
        int columns=Math.min(3,Math.max(1,count));
        int available=Math.max(22,(int)((width-10)/scale)/columns);
        int rows=Math.min(Math.ceilDiv(count,columns),Math.max(1,(int)(above/scale)/CELL_HEIGHT));
        return new Grid(columns,rows,Math.min(Math.max(28,widest+8),available));
    }

    static HudSpace.Rectangle measure(GuiGraphics g,Minecraft mc) {
        return bounds(mc,g.guiWidth(),g.guiHeight(),ClientEvents.layout().get(LayoutSettings.Element.EFFECTS));
    }

    /** 扫描卡片读取同一块状态区域，避免使用假定行高压住倒计时。 */
    public static HudSpace.Rectangle bounds(Minecraft mc,int width,int height,LayoutSettings.Transform style) {
        if(!hudPresent(mc) || !style.visible()) return null;
        int baseline=baseline(height);
        var grid=liveGrid(mc,width,baseline-4,style.scale());
        return new HudSpace.Rectangle(5+grid.width()*.5f,baseline-grid.height()*.5f,grid.width()*.5f,grid.height()*.5f);
    }

    static void hud(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style) {
        rows(mc);
        if(ICONS.isEmpty()) return;
        int baseline=baseline(g.guiHeight());
        float rate=ClientEvents.projection().motionProfile.multiplier*style.animationStrength();
        boolean animated=style.animated() && rate>0 && HologramRenderer.configured(dev.arglasses.projection.ProjectionSettings.Effect.TRANSITION);
        long now=net.minecraft.Util.getMillis();
        advance(now,rate,animated);
        var grid=liveGrid(mc,g.guiWidth(),baseline-4,style.scale());
        if(grid.rows()==0) return;
        float x=Math.clamp(5+style.x(),2,Math.max(2,g.guiWidth()-grid.width()*style.scale()-2));
        float y=Math.clamp(baseline+style.y(),grid.height()*style.scale()+2,g.guiHeight()-2);
        HologramRenderer.screen(g,new HologramRenderer.Panel(x,y,0,0,0,0,style.scale()),()->{
            // 先统一提交所有物理格，原版图标和字体仅在此批次结束后绘制。
            drawLive(g,mc,style,grid,false);
            g.flush();
            drawLive(g,mc,style,grid,true);
        });
    }

    private static void advance(long now,float rate,boolean animated) {
        boolean occupied=false;
        for (var icon:ICONS.values()) {
            long dt=icon.last==0 ? 16 : Math.clamp(now-icon.last,1,120);
            icon.last=now;
            boolean retiring=!icon.active || icon.previousOrder>=0 && icon.previousOrder!=icon.order;
            float step=animated ? Math.min(1,dt*Math.max(.3f,rate)/105f) : 1;
            icon.alpha=Math.clamp(icon.alpha+(retiring ? -step : step),0,1);
            if(icon.previousOrder<0) icon.alpha=0;
            else if(retiring && icon.alpha>.014f) occupied=true;
            icon.enter=Math.max(0,icon.enter-step);
        }
        // 先淡出旧位置再补位。两个图标不会同时出现在同一个格子或交叉遮挡倒计时。
        if(occupied) return;
        var it=ICONS.values().iterator();
        while(it.hasNext()) {
            var icon=it.next();
            if(!icon.active) { it.remove(); continue; }
            if(icon.previousOrder!=icon.order) {
                icon.previousOrder=icon.order;
                icon.alpha=animated ? .08f : 1;
                icon.enter=animated ? 1 : 0;
            }
        }
    }

    private static void drawLive(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,Grid grid,boolean content) {
        for(var icon:ICONS.values()) {
            if(icon.previousOrder<0 || icon.previousOrder>=grid.slots() || icon.alpha<=.014f) continue;
            drawCell(g,mc,style,grid,icon.effect,icon.level,icon.timer,icon.previousOrder,icon.alpha,icon.enter*1.8f,content);
        }
    }

    static void preview(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style) {
        var list=rows(mc);
        if (list.isEmpty()) list=List.of(
                new MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,24000,1),
                new MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION,1200),
                new MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION,160000),
                new MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE,-1));
        var grid=grid(mc,list,g.guiWidth(),baseline(g.guiHeight())-4,style.scale());
        var samples=list;
        HologramRenderer.screen(g,style.panel(),()->{
            g.pose().translate(-grid.width()*.5f,grid.height()*.5f,0);
            for (boolean content : new boolean[]{false,true}) {
                if(content) g.flush();
                for(int i=0;i<Math.min(grid.slots(),samples.size());i++) {
                    var effect=samples.get(i);
                    drawCell(g,mc,style,grid,effect,EffectGlyphs.level(effect.getAmplifier()),duration(effect),i,1,0,content);
                }
            }
            int tint=style.argb(.54f,HologramPalette.CYAN);
            g.renderOutline(0,-grid.height(),grid.width(),grid.height(),tint);
        });
    }

    static float badgeScale(EffectGlyphs.Ink ink) {
        return Math.min(1,Math.min(14/Math.max(1,ink.width()),7.5f/Math.max(1,ink.height())));
    }

    private static void drawCell(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,Grid grid,
                                 MobEffectInstance effect,String level,String timer,int index,float alpha,float rise,boolean content) {
        int center=(index%grid.columns)*grid.cellWidth+grid.cellWidth/2;
        int top=-(index/grid.columns+1)*CELL_HEIGHT;
        var ink=EffectGlyphs.ink(mc.font,level);
        float scale=badgeScale(ink);
        // 上框有厚度。将墨迹中心对准上沿色条中心，缺口随真实字形宽度计算。
        float edge=top+FRAME_TOP+.45f;
        g.pose().pushPose();
        try {
            g.pose().translate(0,-rise,0);
            int tint=style.argb(alpha,harmful(effect)?HologramPalette.WARNING:HologramPalette.ICE);
            if (!content) {
                HologramRenderer.cavity(g,center-10,top+FRAME_TOP,20,FRAME_HEIGHT,0,5.8f,2.5f,
                        style.argb(alpha*.55f*style.background(),0x14283c),
                        style.argb(alpha*.50f*style.border(),0x287e9a),
                        style.argb(alpha*.85f*style.border(),0x73eaff),style.glow(),ink.width()*scale*.5f+1.1f);
                return;
            }
            var sprite=mc.getMobEffectTextures().get(effect.getEffect());
            g.setColor(1,1,1,style.opacity()*alpha);
            g.pose().pushPose();
            try {
                // 奇数宽度的图标也与外框中心线重合。
                g.pose().translate(-.5f,0,0);
                g.blit(center-ICON_SIZE/2,top+ICON_TOP,3,ICON_SIZE,ICON_SIZE,sprite);
            } finally {
                g.pose().popPose();
                g.setColor(1,1,1,1);
            }
            centered(g,mc,timer,center,top+CLOCK_TOP,grid.cellWidth-6,tint);
            g.pose().translate(ink.x(center,scale),ink.y(edge,scale),6);
            g.pose().scale(scale,scale,1);
            g.drawString(mc.font,level,0,0,tint,false);
        } finally { g.pose().popPose(); }
    }

    private static void centered(GuiGraphics g,Minecraft mc,String text,int x,int y,int width,int color) {
        int glyphs=mc.font.width(text);
        float scale=Math.min(1,width/(float)Math.max(1,glyphs));
        g.pose().pushPose();
        try {
            g.pose().translate(x-glyphs*scale*.5f,y+(1-scale)*4,0);
            g.pose().scale(scale,scale,1);
            g.drawString(mc.font,text,0,0,color,false);
        } finally { g.pose().popPose(); }
    }

    public static void drawRows(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,int width,int height,int top,float fade) {
        drawRows(g,mc,style,width,height,top,fade,rows(mc));
    }

    private static void drawRows(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,int width,int height,int top,
                                 float fade,List<MobEffectInstance> list) {
        if(height-top<ROW)return;
        int n=count(list.size(),height+17-top);
        if(n==0)return;
        boolean folded=list.size()>n;
        if(folded && top+n*ROW+8>height) n=Math.max(1,n-1);
        for(int i=0;i<n;i++){
            int y=top+i*ROW;
            var effect=list.get(i);
            int tint=harmful(effect)?HologramPalette.WARNING:HologramPalette.CYAN;
            boolean expiring=!effect.isInfiniteDuration()&&effect.getDuration()<=100;
            float pulse=expiring && style.animated() && ClientEvents.projection().motionProfile.multiplier>0
                    ? .82f+.18f*(float)Math.cos(net.minecraft.Util.getMillis()*.011):1;
            var icon=mc.getMobEffectTextures().get(effect.getEffect());
            g.setColor(1,1,1,style.opacity()*fade);
            try { g.blit(4,y,0,13,13,icon); }
            finally { g.setColor(1,1,1,1); }
            int levels=effect.getAmplifier()+1;
            String time=duration(effect);
            String name=Component.translatable(effect.getDescriptionId()).getString();
            int right=width-5-mc.font.width(time);
            g.drawString(mc.font,mc.font.plainSubstrByWidth(name+" "+levels,Math.max(0,right-25)),
                    20,y+3,style.argb(fade,HologramPalette.ICE),false);
            g.drawString(mc.font,time,right,y+3,style.argb(fade*pulse,tint),false);
            g.fill(2,y+1,3,y+12,style.argb(fade*.65f,tint));
        }
        if(folded && top+n*ROW+8<=height) {
            g.drawString(mc.font,"+"+(list.size()-n),5,top+n*ROW,style.argb(fade,HologramPalette.CYAN),false);
        }
    }

    private static boolean harmful(MobEffectInstance e) {
        return e.getEffect().value().getCategory()==MobEffectCategory.HARMFUL;
    }

    private static String duration(MobEffectInstance effect) {
        return effect.isInfiniteDuration()?"∞":clock(effect.getDuration());
    }

    static String clock(int ticks) {
        long seconds=Math.max(0,(ticks+19L)/20), minutes=seconds/60;
        return minutes>=60 ? (minutes/60)+":"+twoDigits(minutes%60)+":"+twoDigits(seconds%60)
                : minutes+":"+twoDigits(seconds%60);
    }

    private static String twoDigits(long value) { return value<10?"0"+value:Long.toString(value); }
}
