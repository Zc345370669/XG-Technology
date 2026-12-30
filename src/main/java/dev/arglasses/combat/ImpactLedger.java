package dev.arglasses.combat;

import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.arglasses.ui.LayoutSettings.Transform;
import static dev.arglasses.arsenal.ArsenalConfig.*;
import static java.lang.Math.*;

/**
 * 客户端只平滑已结算数值。UUID 防止实体编号复用，单目标固定四个瞬时槽和一个累计槽。
 * 资源重载由游戏纹理管理器处理，数字共用图集和一次带深度的批次。
 */
final class ImpactLedger {
    static final LinkedHashMap<UUID,ImpactLedger> entries=new LinkedHashMap<>(64,.75f,true);
    private static final RenderType TYPE=RenderType.text(dev.arglasses.ARGlasses.id("textures/gui/impact.png"));
    private static final class Pop {long at;int flags;float value;String label;}
    private final Pop[] lane={new Pop(),new Pop(),new Pop(),new Pop()};
    private int cursor,id;
    private double total,observed;
    private final CounterMotion counter=new CounterMotion();
    private static final LinkedHashMap<UUID,Long> revisions=new LinkedHashMap<>();
    static boolean accept(CombatSignal signal){
        if(signal.sequence()<=revisions.getOrDefault(signal.target(),0L))return false;
        revisions.remove(signal.target());revisions.put(signal.target(),signal.sequence());
        if(revisions.size()>512)revisions.pollFirstEntry();
        return true;
    }
    /** 使用绝对快照校正滚动目标，重入不回放历史单次命中或音效。 */
    static void snapshot(CombatSignal s,long time){
        if(!Double.isFinite(s.total())||s.total()<0||s.amount()<0)return;
        var row=entries.computeIfAbsent(s.target(),k->new ImpactLedger());
        if(entries.size()>96)entries.pollFirstEntry();
        row.id=s.entityId();row.anchor=s.anchor();
        row.counter.update(s.total()+row.observed,s.amount(),time);
        row.impulse=s.amount();row.death=0;
        row.total=s.total()+row.observed;row.last=time;
    }
    private Vec3 anchor;
    private long last,death;
    private double impulse;
    private static double ease(double x){x=clamp(x,0.,1.);return x*x*(3-2*x);}
    static void hit(CombatSignal s,int flags,long time){
        var mc=Minecraft.getInstance();
        if(mc.level==null||s.amount()<=0||!(mc.level.getEntity(s.entityId()) instanceof LivingEntity mob))return;
        var row=entries.computeIfAbsent(mob.getUUID(),k->new ImpactLedger());
        if(entries.size()>96)entries.pollFirstEntry();
        if((flags&CombatSignal.OTHER)==0&&HIT_POP.get())
            dev.arglasses.ui.OpticAudio.play((flags&7)==CombatSignal.CRITICAL?"critical":"impact");
        row.id=s.entityId();row.anchor=s.anchor();
        if((flags&CombatSignal.OTHER)!=0||mob instanceof net.minecraft.world.entity.player.Player){
            row.observed+=s.amount();row.total+=s.amount();
            row.counter.update(row.total,s.amount(),time);
        }
        row.impulse=s.amount();row.last=time;row.death=0;
        Pop pop=row.lane[(row.cursor+3)%4];
        if(!HIT_MERGE.get()||pop.flags!=flags||time-pop.at>135){
            pop=row.lane[row.cursor++%4];row.cursor%=4;pop.value=0;
        }
        pop.value+=s.amount();pop.flags=flags;pop.at=time;pop.label=label(pop.value);
    }
    static void tick(long now){
        entries.values().removeIf(a->now-a.last>HIT_HOLD.get()||a.death!=0&&now-a.death>1200);
    }
    static void clear(){entries.clear();revisions.clear();}
    private static String label(double value){
        long tenths=round(value*10);
        return tenths%10==0?Long.toString(tenths/10):tenths/10+"."+tenths%10;
    }
    static void render(RenderLevelStageEvent e,Transform style,long now){
        if(entries.isEmpty()||HIT_ALPHA.get()==0)return;
        var mc=Minecraft.getInstance();
        var buffers=mc.renderBuffers().bufferSource();
        var b=buffers.getBuffer(TYPE);
        var p=e.getPoseStack();
        var eye=e.getCamera().getPosition();
        int remaining=min(44,max(6,dev.arglasses.ui.ClientEvents.projection().markerBudget()));
        for(var slot:entries.reversed().entrySet()){
            var a=slot.getValue();
            var actor=mc.level.getEntity(a.id);
            double h=1.6,half=.32;
            if(actor instanceof LivingEntity target&&target.getUUID().equals(slot.getKey())){
                if(target==mc.player||target.isInvisibleTo(mc.player))continue;
                h=target.getBbHeight();half=target.getBbWidth()*.5;
                if(target.isAlive())a.anchor=target.getPosition(e.getPartialTick().getGameTimeDeltaPartialTick(false)).add(0,h+.38,0);
                else if(a.death==0)a.death=now;
                if(!e.getFrustum().isVisible(target.getBoundingBox().inflate(1)))continue;
            }else if(a.death==0)a.death=now;
            var pos=a.anchor.subtract(eye);
            double dist=pos.length();
            if(dist>HIT_RANGE.get()||dist<.4)continue;
            double gain=style.opacity()*HIT_ALPHA.get(),motion=HIT_MOTION.get();
            double size=style.scale()*HIT_SCALE.get()*(.19+min(.34,dist*.021));
            p.pushPose();
            try{
                p.translate(pos.x,pos.y,pos.z);
                p.mulPose(e.getCamera().rotation());
                p.translate(style.x()*.01,-style.y()*.01,.05);
                long age=now-a.last;
                if(HIT_SUM.get()){
                    double opacity=gain*(1-ease((age-HIT_HOLD.get()+500)/500.));
                    if(a.death!=0)opacity*=1-ease((now-a.death-810)/390.);
                    double pulse=motion*a.counter.pulse(now);
                    double bump=a.impulse>0?motion*min(.26,.08+a.impulse*.014)*exp(-age*.008)*sin(age*.018):0;
                    // 数值滚动只占一个累计锚点，短暂补间中沿用最近一帧的实际显示值。
                    double shown=a.counter.shown(now);
                    if(shown>=.05)print(b,p,label(shown),0,.21+pulse*.24+bump*.21,
                        size*(1.12+bump+.38*pulse),pulse>.33?0xfffef2:age<89&&a.impulse>=9?0xfff6d0:0xffd47c,opacity);
                }
                if(!HIT_POP.get())continue;
                // 让弹字贴近可见侧，避免放在生物身体中心时只露出半个数字。
                // 保留深度测试，不在远处拉出穿墙字幕。
                p.translate(0,0,min(dist*.18,min(.95,half*1.44+.11)));
                for(int i=0;i<4;i++){
                    var pop=a.lane[i];
                    double t=(now-pop.at)/930.;
                    if(pop.label==null||t<0||t>=1)continue;
                    boolean critical=(pop.flags&7)==CombatSignal.CRITICAL;
                    int rgb=critical?0xffbd48:(pop.flags&16)!=0?0xff865b:(pop.flags&64)!=0?0xff9853:
                        (pop.flags&128)!=0?0x55efff:(pop.flags&32)!=0?0xcaeaff:0xf1faff;
                    double bounce=exp(-pow((t-.12)*13,2))*motion*(critical?.68*HIT_CRIT.get():.28);
                    double scale=size*(.77+bounce+min(.22,pop.value*.008))*(1-motion*.20*(1-ease(t/.075)));
                    print(b,p,pop.label,(i%2==0?1:-1)*(min(.89,half+.26)+motion*t*.30),
                        -.49-h*.27-(i/2)*size*1.26+motion*.46*t,scale,rgb,gain*(1-ease((t-.52)/.48)));
                }
            }finally{p.popPose();}
            if(--remaining<=0)break;
        }
        buffers.endBatch(TYPE);
    }
    private static void print(VertexConsumer v,PoseStack p,String text,double x,double y,double size,int rgb,double opacity){
        if(opacity<.025)return;
        var m=p.last().pose();
        float w=(float)size*.65f;
        // 数字图集等宽，句点两边各收紧留白，使小数保持视觉居中。
        float kern=w*.23f,left=(float)x-text.length()*w*.5f+(text.indexOf('.')<0?0:kern);
        for(int i=0;i<text.length();i++,left+=w){
            char c=text.charAt(i);int k=c=='.'?10:c-'0';
            if(k==10)left-=kern;
            for(int pass=0;pass<2;pass++){
                int color=(int)(clamp(opacity,0.,1.)*(pass==0?154:255))<<24|(pass==0?0x09192b:rgb);
                for(int j=0;j<4;j++){
                    int dx=j>=2?1:0,dy=j==0||j==3?1:0;
                    v.addVertex(m,left+w*dx,(float)(y+(dy-.5)*size-(pass==0?.027:0)),pass*.002f)
                     .setColor(color).setUv((k+dx)/11f,1-dy).setLight(15728880);
                }
            }
            if(k==10)left-=kern;
        }
    }
}
