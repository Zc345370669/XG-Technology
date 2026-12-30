package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;
import dev.arglasses.arsenal.ArsenalPlan;
import dev.arglasses.arsenal.ArsenalConfig;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;

/** 在宿主绘制时按完整面片采样。共享世界空间池，不重放模型或注册实体。 */
final class DigitalDissolve implements MultiBufferSource, VertexConsumer {
    static final double BODY_END=.83;
    private static final int LIMIT=4096;
    private static final boolean QA=Boolean.getBoolean("arglasses.arsenalFieldQa");
    private static final class Pixel {
        double x,y,z,born;
        float vx,vy,vz,size,life;
        int color;
    }
    private static final Pixel[] pixels=new Pixel[LIMIT];
    private static int live;
    private static double clock;
    private record Id(UUID mission,int index){}
    private static final Map<Id,Double> emitted=new HashMap<>();
    static void clear(){emitted.clear();live=0;}
    static void advance(double now,Collection<ArsenalClient.Snapshot> frames){
        clock=now;
        if(!emitted.isEmpty())emitted.keySet().removeIf(k->frames.stream().noneMatch(f->f.state().id().equals(k.mission)));
        int n=live;
        for(int i=live-1;i>=0;i--){
            var p=pixels[i];
            if(now-p.born>=p.life||frames.isEmpty()){
                pixels[i]=pixels[--live];pixels[live]=p;
            }
        }
        if(QA&&n>0&&live==0)LogUtils.getLogger().info("CP7 live particles=0");
    }
    static void draw(BufferBuilder out,Matrix4f m,Vec3 eye,Vec3 right,Vec3 up){
        double limit=ArsenalConfig.MODELS.get();
        for(int i=0;i<live;i++){
            var p=pixels[i];
            double dt=Math.max(0,clock-p.born),u=dt/p.life;
            // 速度按 (1-u)^2 衰减，用积分让不同视角与帧率得到相同的世界坐标。
            double travel=dt*(1-u+u*u/3);
            double x=p.x+p.vx*travel,y=p.y+p.vy*travel,z=p.z+p.vz*travel;
            double dist=eye.distanceToSqr(x,y,z);
            if(dist>limit*limit||dist<.36)continue;
            float fade=(float)((1-u)*(1-u*u)*Math.min(1,(limit-Math.sqrt(dist))/12));
            if(fade<.015)continue;
            float size=(float)(Math.max(p.size,Math.min(.32,Math.sqrt(dist)*.00132))*(1-.54*u));
            float a=(float)right.x*size,b=(float)right.y*size,c=(float)right.z*size;
            float d=(float)up.x*size,e=(float)up.y*size,f=(float)up.z*size;
            int color=((int)(fade*255)<<24)|p.color;
            float X=(float)x,Y=(float)y,Z=(float)z;
            ArsenalRenderer.quad(out,m,X-a-d,Y-b-e,Z-c-f,X+a-d,Y+b-e,Z+c-f,X+a+d,Y+b+e,Z+c+f,X-a+d,Y-b+e,Z-c+f,color);
        }
    }

    private final MultiBufferSource delegate;
    private final Matrix4f inverse;
    private final Vector3f local=new Vector3f();
    private final Vec3 center,axis,velocity;
    private final int seed;
    private final double previous,progress,radius,density;
    private final boolean moving;
    private VertexConsumer dest;
    private int width,vertex,face,channel,removed,spawned;
    private boolean skip;
    private final Id id;
    DigitalDissolve(MultiBufferSource buffers,Matrix4f world,UUID mission,int index,ArsenalPlan.Unit unit,Vec3 center,
                    double age,int stop,double life,int tier,int detail){
        delegate=buffers;inverse=new Matrix4f(world).invert();this.center=center;
        id=new Id(mission,index);seed=unit.seed()^mission.hashCode()^index*7919;
        moving=unit.crossing();radius=unit.radius();axis=Rift.normal(unit,unit.forward(age,stop));
        velocity=unit.position(age,stop).subtract(unit.position(age-.25,stop)).scale(4);
        // 保持穿越前半程的材质，回收末段才执行解构。
        progress=Math.clamp((life-.54)/(BODY_END-.54),0.,1.);
        previous=emitted.getOrDefault(id,Math.max(0,progress-.14));
        density=Math.min(1,(detail>10?.62:.39)*(tier>=3?.45:tier==2?.70:1)*ArsenalConfig.PARTICLES.get());
    }
    void finish(){
        emitted.put(id,Math.max(progress,previous));
        if(QA)LogUtils.getLogger().info("CP7 exit {} camera={} p={} center={} velocity={} faces={} removed={} new={} live={}",
            id,dev.arglasses.client.camera.ReconCameraRenderer.capturing()?"bird":"main",progress,center,velocity,face,removed,spawned,live);
    }
    public VertexConsumer getBuffer(RenderType type){
        dest=delegate.getBuffer(type);
        if(type.mode()!=VertexFormat.Mode.QUADS && type.mode()!=VertexFormat.Mode.TRIANGLES)return dest;
        width=type.mode()==VertexFormat.Mode.QUADS?4:3;vertex=0;channel++;
        return this;
    }
    private static double random(int h){
        h^=h>>>16;h*=0x7feb352d;h^=h>>>15;h*=0x846ca68b;h^=h>>>16;
        return (h&0x7fffffff)/2147483648.;
    }
    public VertexConsumer addVertex(float x,float y,float z){
        if(vertex++%width==0){
            int h=seed+ ++face*0x9e3779b9+channel*233;
            inverse.transformPosition(x,y,z,local);
            double dx=local.x-center.x,dy=local.y-center.y,dz=local.z-center.z;
            double longitudinal=Math.clamp(.5+(dx*axis.x+dy*axis.y+dz*axis.z)/(1.85*radius),0,1);
            // 按模型沿门法线的位置逐片消隐。保留原始速度，让最后的微片向裂口内侧收束。
            double at=.115+(moving?1-longitudinal:longitudinal)*.847+random(h)*.038;
            skip=at<=progress;
            if(skip){
                removed++;
                if(at>previous && random(h+31)<density && live<LIMIT && spawned<160 &&
                        dx*dx+dy*dy+dz*dz<radius*radius*6){
                    var p=pixels[live];if(p==null)p=pixels[live]=new Pixel();
                    live++;spawned++;
                    double lag=Math.min(2.5,(progress-at)*ArsenalPlan.EXIT*BODY_END);
                    p.born=clock-lag;p.life=(float)(4.1+random(h+28)*1.12);
                    p.x=local.x-velocity.x*lag;p.y=local.y-velocity.y*lag;p.z=local.z-velocity.z*lag;
                    double drift=.035+.025*radius;
                    p.vx=(float)(velocity.x-axis.x*.09+dx*.065+(random(h+1)-.5)*drift);
                    p.vy=(float)(velocity.y-axis.y*.09+dy*.048+random(h+2)*drift);
                    p.vz=(float)(velocity.z-axis.z*.09+dz*.065+(random(h+3)-.5)*drift);
                    p.size=(float)((.018+radius*.012)*(.6+random(h+5)));
                    p.color=random(h+7)<.29?0xe2fbff:random(h+8)<.5?0x58e5ff:0x2ca8ff;
                }
            }
        }
        if(!skip)dest.addVertex(x,y,z);return this;
    }
    public VertexConsumer setColor(int r,int g,int b,int a){if(!skip)dest.setColor(r,g,b,a);return this;}
    public VertexConsumer setUv(float u,float v){if(!skip)dest.setUv(u,v);return this;}
    public VertexConsumer setUv1(int u,int v){if(!skip)dest.setUv1(u,v);return this;}
    public VertexConsumer setUv2(int u,int v){if(!skip)dest.setUv2(u,v);return this;}
    public VertexConsumer setNormal(float x,float y,float z){if(!skip)dest.setNormal(x,y,z);return this;}
}
