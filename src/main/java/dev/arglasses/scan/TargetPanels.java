package dev.arglasses.scan;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.upgrade.ScanTiers;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;

/** 实体世界锚点通过当前摄像机矩阵投影。在最终 GUI 中按可用空间放置，框体向两侧展开。 */
public final class TargetPanels {
    private static final List<Card> CARDS=new ArrayList<>(16);
    private static final Vector4f POINT=new Vector4f();
    private record Card(int id, float x, float y, float scale, int width, int height, String name, String distance,
                        String life, float health, String status, IntelMotion motion, Transform style, Targets.Observation target) {}

    private TargetPanels() {}
    public static void clear() { CARDS.clear(); }
    public static boolean showing(int id) {
        for(var c:CARDS) if(c.id==id && !c.life.isEmpty() && c.motion.health()>.3f && c.motion.width()>=.86f) return true;
        return false;
    }

    public static void capture(RenderLevelStageEvent event, Minecraft mc, ProjectionSettings config,
                               Transform style, Targets.Observation focus, Targets.Observation optic, boolean compact) {
        clear();
        if (!config.scanPanels || !style.visible() || style.opacity() <= 0) return;
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var avoidance = hudBounds(mc);
        if (compact) {
            if (optic!=null) queue(event,mc,config,style,optic,partial,true,avoidance);
            updateHolds(config);
            return;
        }
        if (focus!=null) queue(event,mc,config,style,focus,partial,false,avoidance);
        for (var target:Targets.marks()) {
            if (CARDS.size()>=Targets.intelLimit()) break;
            if (target!=focus) queue(event,mc,config,style,target,partial,false,avoidance);
        }
        updateHolds(config);
    }

    private static void updateHolds(ProjectionSettings config) {
        for (var card : CARDS) Targets.intelPopulation(card.target,CARDS.size(),config.scanIntelOpen);
    }

    /** 独立镜内的缩放由宿主负责，精简读数放在主画面侧边，避免挡住中心镜片。 */
    public static void captureScopeIntel(RenderLevelStageEvent event,Minecraft mc,ProjectionSettings config,
                                         Transform style,Targets.Observation focus) {
        clear();
        if(focus==null || !config.scanPanels || !style.visible() || style.opacity()<=0) return;
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        queue(event,mc,config,style,focus,partial,true,hudBounds(mc));
        if(CARDS.isEmpty()) return;
        var card=CARDS.getFirst();
        float screenW=mc.getWindow().getGuiScaledWidth();
        float half=card.width*card.scale*.5f;
        float left=screenW*.72f+half, right=screenW-half-6;
        if(left>right) { clear(); return; }
        float x=Math.clamp(screenW*.82f+style.x(),left,right);
        CARDS.set(0,new Card(card.id,x,card.y,card.scale,card.width,card.height,card.name,card.distance,
                card.life,card.health,card.status,card.motion,card.style,card.target));
        updateHolds(config);
    }

    private static void queue(RenderLevelStageEvent e, Minecraft mc, ProjectionSettings c, Transform style,
                              Targets.Observation target, float partial, boolean compact, HudBounds avoidance) {
        var entity=target.entity;
        if (!(entity instanceof LivingEntity living) || !Targets.valid(mc,entity) || !target.visible()
                || !Targets.intelSelected(target) || target.distance()>80 || !e.getFrustum().isVisible(entity.getBoundingBox().inflate(.75))) return;
        boolean animated=style.animated() && c.motionProfile.multiplier>0;
        IntelMotion motion=Targets.scanned(target) ? IntelMotion.at(Targets.intelAge(target,partial),
                c.scanIntelOpen,(animated ? c.scanIntelOpen : 0)+Targets.intelHold(target),c.scanIntelContentFade,c.scanPanelFade,animated)
                : new IntelMotion(1,1,1,1,0);
        if (motion.width()<=0 && motion.beam()<=0) return;

        var font=mc.font;
        String name=font.plainSubstrByWidth(entity.getDisplayName().getString(),98);
        String distance=c.scanDistance ? Component.translatable("scan.arglasses.distance",Math.round(target.distance())).getString() : "";
        boolean hasLife=c.scanLife && Float.isFinite(target.health()) && target.maxHealth()>0;
        String life=hasLife?(int)Math.ceil(target.health())+"/"+(int)Math.ceil(target.maxHealth()):"";
        String status=compact || !c.scanThreat ? "" : status(living,font);
        int width=Math.clamp(Math.max(font.width(status)+10,Math.max(font.width(name)+font.width(distance)+16,
                font.width(life)+(compact?12:61))),55,156);
        int height=(hasLife?24:13)+(status.isEmpty()?0:10);
        float scale=c.scanPanelScale*style.scale()*(compact?.83f:1);
        if (c.intelDistanceScale) scale*=ScanTiers.scale(target.distance(),c.intelScaleStart,c.intelScaleMinimum);
        int screenW=mc.getWindow().getGuiScaledWidth(),screenH=mc.getWindow().getGuiScaledHeight();
        scale=Math.min(scale,Math.min((screenW-12f)/width,(screenH-20f)/height));
        if(scale<=0) return;
        Vec3 root=entity.getPosition(partial);
        if(!project(e,root.add(0,entity.getBbHeight()*.87,0))) return;
        float x=(.5f+.5f*POINT.x/POINT.w)*screenW;
        float y=(.5f-.5f*POINT.y/POINT.w)*screenH;
        if(x<0 || x>screenW || y<0 || y>screenH) return;
        float bodyPad=Math.clamp((float)(140*entity.getBbWidth()/Math.max(1,target.distance())),8,42);
        if(compact) bodyPad+=20;
        float half=width*scale*.5f, h=height*scale*.5f;
        float offset=(c.scanPanelOffset-.35f)*24;
        float centerY=Math.clamp(y+style.y()-20,9+h,Math.max(9+h,screenH-h-24));
        // 对应同一目标依次尝试贴身、上移及下移，使用缩放后范围检测重叠。
        int choices=27;
        // 预留生命等常驻信息的左下区域；状态图标向上展开时同步扩大预留区。
        for (int index=-1;index<choices;index++) {
            if (index>=0 && index==target.intelPlacement) continue;
            int slot=index<0?target.intelPlacement:index;
            if (slot<0) continue;
            int side=slot%3;
            int lane=slot/3;
            float candidate=side==2? x+style.x()
                    : x+(side==0?1:-1)*(half+bodyPad+offset)+style.x();
            candidate=Math.clamp(candidate,half+5,screenW-half-5);
            float separation=height*scale+5;
            float candidateY=Math.clamp(centerY+(lane==0?0:lane%2==0?lane/2*separation:-(lane+1)/2*separation)
                    -(side==2? h+23:0),9+h,Math.max(9+h,screenH-h-24));
            if(candidate-half<5 || candidate+half>screenW-5) continue;
            if(c.scanAvoid && (near(candidate,candidateY,half,h,screenW/2f,screenH/2f,17,16)
                    || near(candidate,candidateY,half,h,screenW/2f,screenH-15,Math.min(110,screenW/3f),14)
                    || avoidance.stack && near(candidate,candidateY,half,h,49,screenH-38,49,38)
                    || reserved(candidate,candidateY,half,h,avoidance.effects)
                    || reserved(candidate,candidateY,half,h,avoidance.lead)
                    || reserved(candidate,candidateY,half,h,avoidance.drop)
                    || near(candidate,candidateY,half,h,x,y,bodyPad*.5f,8)
                    || overlaps(candidate,candidateY,half,h))) continue;
            target.intelPlacement=slot;
            Targets.intelShown(target);
            CARDS.add(new Card(entity.getId(),candidate,candidateY,scale,width,height,name,distance,life,
                    Math.clamp(target.health()/Math.max(1,target.maxHealth()),0,1),status,motion,style,target));
            return;
        }
    }

    private record HudBounds(boolean stack, dev.arglasses.display.HudSpace.Rectangle effects,
                             dev.arglasses.display.HudSpace.Rectangle lead, dev.arglasses.display.HudSpace.Rectangle drop) {}

    private static boolean reserved(float x,float y,float half,float h,dev.arglasses.display.HudSpace.Rectangle rect) {
        return rect!=null && near(x,y,half,h,rect.x(),rect.y(),rect.halfWidth(),rect.halfHeight());
    }

    private static HudBounds hudBounds(Minecraft mc) {
        var layout=dev.arglasses.ui.ClientEvents.layout();
        var style=layout.get(dev.arglasses.ui.LayoutSettings.Element.EFFECTS);
        var bounds=dev.arglasses.ui.EffectPanel.bounds(mc,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight(),style);
        if (bounds!=null) {
            float dw=bounds.halfWidth()*style.scale(), dh=bounds.halfHeight()*style.scale();
            float x=bounds.x()-bounds.halfWidth()+dw+style.x(), y=bounds.y()+bounds.halfHeight()-dh+style.y();
            bounds=new dev.arglasses.display.HudSpace.Rectangle(x,y,dw,dh);
        }
        // 弹道显示可用时，为动态刻度及读数保留空间。其余时间让情报卡保持靠近实体。
        var leadStyle=layout.get(dev.arglasses.ui.LayoutSettings.Element.LEAD);
        var dropStyle=layout.get(dev.arglasses.ui.LayoutSettings.Element.ARTILLERY);
        float cx=mc.getWindow().getGuiScaledWidth()*.5f, cy=mc.getWindow().getGuiScaledHeight()*.5f;
        var options=dev.arglasses.ui.ClientEvents.projection();
        var lead=leadStyle.visible() && dev.arglasses.ui.ClientEvents.allows(ProjectionSettings.Feature.LEAD)
                && dev.arglasses.ballistic.AimOverlay.available(false) ? new dev.arglasses.display.HudSpace.Rectangle(
                        cx+leadStyle.x(),cy-36+leadStyle.y(),Math.min(112,options.leadLength)*leadStyle.scale()*.5f+9,19) : null;
        var drop=dropStyle.visible() && dev.arglasses.ui.ClientEvents.allows(ProjectionSettings.Feature.ARTILLERY)
                && dev.arglasses.ballistic.AimOverlay.available(true) ? new dev.arglasses.display.HudSpace.Rectangle(
                        cx-48+dropStyle.x(),cy+dropStyle.y(),22,45*dropStyle.scale()) : null;
        return new HudBounds(!layout.legacyVitals().contains(dev.arglasses.ui.LayoutSettings.Element.HEALTH),bounds,lead,drop);
    }

    private static boolean project(RenderLevelStageEvent e,Vec3 point) {
        var cam=e.getCamera().getPosition();
        POINT.set((float)(point.x-cam.x),(float)(point.y-cam.y),(float)(point.z-cam.z),1);
        e.getModelViewMatrix().transform(POINT);
        e.getProjectionMatrix().transform(POINT);
        return POINT.w>.1f;
    }

    private static boolean overlaps(float x,float y,float w,float h) {
        for(var card:CARDS)
            if(near(x,y,w,h,card.x,card.y,card.width*card.scale*.5f+4,card.height*card.scale*.5f+4)) return true;
        return false;
    }

    private static boolean near(float x,float y,float w,float h,float ox,float oy,float ow,float oh) {
        return Math.abs(x-ox)<w+ow && Math.abs(y-oy)<h+oh;
    }

    private static String status(LivingEntity entity,Font font) {
        var text=new StringBuilder();
        if(entity.getArmorValue()>0)
            append(text,Component.translatable("scan.arglasses.armor",entity.getArmorValue()).getString());
        int effects=0;
        for(var effect:entity.getActiveEffects()) {
            if(!effect.showIcon()) continue;
            if(effects<2) append(text,Component.translatable(effect.getDescriptionId()).getString());
            effects++;
        }
        if(effects>2) append(text,"+"+(effects-2));
        return font.plainSubstrByWidth(text.toString(),146);
    }

    private static void append(StringBuilder s,String text) {
        if(!s.isEmpty()) s.append(" · ");
        s.append(text);
    }

    /** 将已显示的扫描卡和锁定卡作为摄像窗避让区域。普通卡短暂穿过时不强制移动。 */
    public static void reserve(java.util.List<dev.arglasses.client.camera.ReconPlacement.Zone> zones) {
        var locked = Targets.lockedTarget();
        for (var card : CARDS) {
            if (card.motion.width() < .3f) continue;
            zones.add(new dev.arglasses.client.camera.ReconPlacement.Zone(card.x, card.y,
                    card.width * card.scale * .5f + 4, card.height * card.scale * .5f + 4,
                    locked == card.target ? 3 : .65f));
        }
    }

    public static void drawHud(GuiGraphics g,Minecraft mc) {
        for(var card:CARDS) {
            if (!Targets.valid(mc, card.target.entity)) continue;
            var s=card.style;
            // 锚点仍来自实体的世界投影，卡片几何使用屏幕安全空间的独立法线。
            var plane=dev.arglasses.hologram.ProjectionFeedback.pose(s, .46f).plane(card.x,card.y,s.depth(),card.scale,
                    s.pitch()+6,s.yaw()-9,s.roll(),420,card.width*1.2f,s.perspective());
            HologramRenderer.panel(g,HologramRenderer.Space.ENTITY,plane,0,0,1,null,
                    () -> HologramRenderer.material(s, () -> paint(g,mc.font,card)));
        }
    }

    private static void paint(GuiGraphics g,Font font,Card c) {
        var m=c.motion;
        var s=c.style;
        int tint=0x65e7ff;
        int edge=Math.round(c.width*.5f*m.width()), top=-c.height/2, bottom=top+c.height;
        if(edge>0) {
            // 背板随宽度与动画一起抬升。前框仍是独立平面，保证文字始终可读。
            HologramRenderer.cavity(g,-edge,top,edge*2,bottom-top,1,6+3*m.width(),2.15f,
                    s.argb(.7f*s.background(),0x071c2b),
                    s.argb(.62f*m.width()*s.border(),0x266b88),
                    s.argb(.86f*s.border()*m.width(),tint),s.glow(),0);
        }
        if(m.beam()>0) g.vLine(0,top-2,bottom+2,s.argb(m.beam(),tint));
        if(m.text()<.02f || m.width()<.86f) return;
        int half=c.width/2;
        g.drawString(font,c.name,-half+4,top+3,s.argb(m.text(),0xf3ffff),false);
        if(!c.distance.isEmpty()) g.drawString(font,c.distance,half-4-font.width(c.distance),top+3,s.argb(m.text(),tint),false);
        if(!c.life.isEmpty() && m.health()>.02f) {
            g.drawString(font,c.life,-half+4,top+13,s.argb(m.health(),0xf3ffff),false);
            int from=-half+9+font.width(c.life), to=half-4;
            if(to-from>=12) {
                g.fill(from,top+16,to,top+19,s.argb(m.health()*.31f,tint));
                HologramRenderer.energy(g,from,top+16,Math.round((to-from)*c.health),3,s.argb(m.health(),tint));
            }
        }
        if(!c.status.isEmpty() && m.state()>.02f)
            g.drawString(font,c.status,-half+4,bottom-9,s.argb(m.state(),tint),false);
    }
}
