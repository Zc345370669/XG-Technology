package dev.arglasses.sandbox;

import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.*;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import java.util.*;
import static java.lang.Math.*;
import static dev.arglasses.sandbox.TableScene.*;
import static dev.arglasses.sandbox.FieldGuide.*;

/** 只写颜色的辅助层。由方块轮廓形状拆面批量绘制，所有提示遵守场景深度。 */
final class GuideInk {
    record Label(Vec3 at,String text){}
    static final Vec3 UP=new Vec3(0,1,0);
    static void render(RenderLevelStageEvent e){
        var eye=e.getCamera().getPosition();
        double t=ticks+e.getPartialTick().getGameTimeDeltaPartialTick(false);
        var m=e.getPoseStack().last().pose();
        var out=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        List<Label> labels=new ArrayList<>();
        double fade=(mc.player.hurtTime>0?.24:escape?.32:1)*(mc.player.isUnderWater()?1.18:level.isNight()?.82:1);
        int left=quality==0?7:quality>=2?24:13;
        for(var g:Findings.groups){
            var h=g.near();
            if(left<=0)break;
            if(h.item()!=null&&h.item().isRemoved()||!e.getFrustum().isVisible(AABB.ofSize(h.pos(),2,2,2)))continue;
            double alpha=fade*Findings.gain*clamp((t-h.first())/6,0.,1.)*min(1,(1200+h.last()-t)/24);
            // 各矿脉相位来自发现时刻。显影后光带沿模型面往返，越过端点时没有跳变。
            double flow=.5-.5*cos((t-h.first())*.112*Findings.motion);
            if(h.value()>=3)alpha*=.84+.16*sin(t*.23);
            for(var hit:g.members()){
                if(left--<=0)break;
                if(hit.item()!=null){
                    var p=hit.pos().subtract(eye);
                    halo(out,m,p.add(0,.1,0),.31,hit.rgb(),alpha);
                    halo(out,m,p.add(0,.14+flow*.35,0),.24,hit.rgb(),alpha*.6);
                }else if(hit.distance()<15&&level.hasChunkAt(hit.block())){
                    var block=hit.block();
                    try{
                        var state=level.getBlockState(block);
                        if(Relief.world==level&&paint(out,m,block,eye,state,h.rgb(),flow,alpha))continue;
                        var shape=state.getShape(level,block);
                        int budget=10;
                        for(var box:shape.toAabbs()){
                            if(budget--<=0)break;
                            surface(out,m,box.move(block).move(eye.scale(-1)).inflate(.005),h.rgb(),flow,alpha);
                        }
                    }catch(RuntimeException unsupported){break;}
                }
            }
            var center=h.pos().add(eye.subtract(h.pos()).normalize().scale(h.item()==null?.84:.12)).add(0,h.item()==null?.45:.64,0);
            if(locked(h))halo(out,m,center.subtract(eye),.21+.04*sin(t*.34),h.rgb(),.93);
            if(labels.size()<(escape?0:mc.player.hurtTime>0?1:3)&&Findings.visible(eye,h.pos(),h.block())&&
                labels.stream().noneMatch(l->l.at.subtract(eye).normalize().dot(center.subtract(eye).normalize())>.986))
                labels.add(new Label(center,(locked(h)?"◆ ":"")+h.name()+" ×"+g.count()+" · "+Findings.names[h.value()]+"  "+round(h.distance())+" m  Δ"+round(h.pos().y-mc.player.getY())));
        }
        for(var p:danger)surface(out,m,new AABB(p).move(eye.scale(-1)).inflate(.008),0xff353f,.5,.66);
        for(var mob:hostiles)halo(out,m,mob.subtract(eye).add(0,.08,0),.61,0xff4944,.84);
        if(assist){
            Vec3 from=mc.player.position().add(0,.8,0),to=advice==null?from.add(0,4,0):Vec3.atCenterOf(advice);
            Vec3 dir=to.subtract(from).normalize();
            Vec3 right=new Vec3(e.getCamera().getLeftVector()).scale(.043);
            for(double i=.8;i<min(8,to.distanceTo(from));i+=.44){
                var p=from.add(dir.scale(i));var at=BlockPos.containing(p);
                boolean known=advice!=null&&level.hasChunkAt(at);
                int rgb=!known?0x97a4b0:bad(level.getBlockState(at))?0xff3030:0xff9828;
                var v=p.subtract(eye);var w=v.add(dir.scale(.25));
                Trail.quad(out,m,v.subtract(right),v.add(right),w.add(right),w.subtract(right),rgb,.9);
                if(!known&&i>1.8)break;
            }
            labels.add(new Label(from.add(dir.scale(1.35)),"⚠ Y "+mc.player.getBlockY()+"  ΔY "+(advice==null?"?":advice.getY()-mc.player.getBlockY())+"  未验证 · 非通路"));
        }
        var mesh=out.build();
        if(mesh!=null){
            var old=RenderSystem.getShader();
            try{
                RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();RenderSystem.setShader(GameRenderer::getPositionColorShader);BufferUploader.drawWithShader(mesh);
            }finally{RenderSystem.depthMask(true);RenderSystem.enableCull();RenderSystem.disableBlend();RenderSystem.setShader(()->old);}
        }
        for(var l:labels)Trail.label(e,l.at,l.text);
    }
    static void halo(BufferBuilder b,Matrix4f m,Vec3 p,double r,int rgb,double a){
        for(int j=0;j<32;j++){
            double u=j*PI/16,v=u+PI/16;
            var x=new Vec3(cos(u),0,sin(u));var y=new Vec3(cos(v),0,sin(v));
            Trail.quad(b,m,p.add(x.scale(r)),p.add(y.scale(r)),p.add(y.scale(r+.037)),p.add(x.scale(r+.037)),rgb,a);
        }
    }
    /** 使用沙盘已有的烘焙顶点，不假定矿石或设备是立方体。按面插值扫过的窄带，
     * 向眼侧偏移几毫米避免深度冲突。非静态模型与超预算网格回退轮廓形状。 */
    private static boolean paint(BufferBuilder out,Matrix4f m,BlockPos block,Vec3 eye,
        net.minecraft.world.level.block.state.BlockState state,int rgb,double phase,double alpha){
        var style=Relief.style(state,block);
        if(style.faces().isEmpty()||style.faces().size()>48||
            !style.block().equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))return false;
        Vec3 o=Vec3.atLowerCornerOf(block).subtract(eye);
        o=o.subtract(o.normalize().scale(.007));
        Vec3[] points=new Vec3[4];
        for(var face:style.faces()){
            if(face.side()<6&&level.getBlockState(block.relative(Direction.values()[face.side()])).canOcclude())continue;
            int[] v=face.vertices();
            for(int i=0;i<4;i++)points[i]=o.add(Float.intBitsToFloat(v[i*8]),Float.intBitsToFloat(v[i*8+1]),Float.intBitsToFloat(v[i*8+2]));
            Vec3 p=points[0],q=points[1],r=points[2],s=points[3];
            double u=phase*.93;
            double incidence=abs(q.subtract(p).cross(s.subtract(p)).normalize().dot(p.normalize()));
            double rim=pow(1-incidence,2);
            double start=max(0,u-.21);
            Trail.quad(out,m,p.lerp(s,start),q.lerp(r,start),q.lerp(r,u),p.lerp(s,u),rgb,alpha*(.08+.11*rim));
            Trail.quad(out,m,p,q,r,s,rgb,Findings.opacity*alpha*(.66+.51*rim));
            Trail.quad(out,m,p.lerp(s,u),q.lerp(r,u),q.lerp(r,u+.069),p.lerp(s,u+.069),rgb,.58*alpha);
            Trail.quad(out,m,p.lerp(s,u),q.lerp(r,u),q.lerp(r,u+.013),p.lerp(s,u+.013),0xf8fbff,.78*alpha);
            for(int i=0;i<4;i++){
                var a=points[i];var b=points[(i+1)%4];
                Trail.quad(out,m,a,b,b.lerp(points[(i+2)%4],.012),a.lerp(points[(i+3)%4],.012),rgb,alpha*(.38+.55*rim));
            }
        }
        return true;
    }
    /** 每个面单独生成横向扫描带、边缘高光与底色。 */
    static void surface(BufferBuilder out,Matrix4f m,AABB box,int color,double f,double a){
        var p=new Vec3(box.minX,box.minY,box.minZ);
        var x=new Vec3(box.getXsize(),0,0);var y=UP.scale(box.getYsize());var z=new Vec3(0,0,box.getZsize());
        for(int i=0;i<2;i++){
            panel(out,m,p.add(z.scale(i)),x,y,color,f,a);
            panel(out,m,p.add(x.scale(i)),z,y,color,f,a);
            panel(out,m,p.add(y.scale(i)),x,z,color,f,a);
        }
    }
    static void panel(BufferBuilder out,Matrix4f m,Vec3 p,Vec3 x,Vec3 y,int c,double f,double a){
        var q=p.add(x);var r=q.add(y);var s=p.add(y);
        Trail.quad(out,m,p,q,r,s,c,Findings.opacity*a);
        // 柔光窗随材质横切，短角标保留原方块纹理和相邻矿石间的空隙。
        for(int side=0;side<2;side++){
            var anchor=p.add(y.scale(side)).add(x.scale(side));
            var span=x.scale(side==0?.24:-.24);
            var band=y.scale(side==0?.041:-.041);
            Trail.quad(out,m,anchor,anchor.add(span),anchor.add(span).add(band),anchor.add(band),0xe2fbff,.78*a);
        }
        var l=p.add(y.scale(f*.94));var w=l.add(y.scale(.055));
        var glow=p.add(y.scale(max(0,f*.94-.16)));
        Trail.quad(out,m,glow,glow.add(x),l.add(x),l,c,.14*a);
        Trail.quad(out,m,l,l.add(x),w.add(x),w,c,.49*a);
        for(int j=0;j<2;j++){
            var u=x.scale(j);var v=y.scale(j);
            var du=x.scale(j==0?.018:-.018);var dv=y.scale(j==0?.018:-.018);
            Trail.quad(out,m,p.add(u),s.add(u),s.add(u).add(du),p.add(u).add(du),c,a);
            Trail.quad(out,m,p.add(v),q.add(v),q.add(v).add(dv),p.add(v).add(dv),c,a);
        }
    }
}
