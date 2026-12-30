package dev.arglasses.scan;

import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.arglasses.sandbox.Road;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import static java.lang.Math.*;
import dev.arglasses.projection.ProjectionSettings;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 数据流入侵。仅消费已展开的半格表面，不改变服务端结算或探测顺序。
 * 每个实例属于一次扫描，切换维度或释放扫描时随 SurfaceSweep 一起回收。
 */
final class DataIngress {
    private record Strand(Vec3 foot, double path, int seed, double height, int nx, int nz, boolean wet) {}
    private final java.util.ArrayList<Strand> streams=new java.util.ArrayList<>();
    private int index,waterIndex;

    /** 固定世界坐标散列，让柱束的疏密和码纹在观察者转身后仍保持连续。 */
    private static int mix(int i){
        i=(i^(i>>>16))*0x7feb352d;
        i=(i^(i>>>15))*0x846ca68b;
        return (i^(i>>>16))&0x7fffffff;
    }

    /** 客户端逻辑帧内限定射线数。只在落点本列向上寻找净空，洞顶会截断流柱。 */
    void sample(SurfaceSweep sweep){
        var mc=Minecraft.getInstance();
        var tiles=sweep.front.tiles();
        int room=26;
        while(index<tiles.size()&&room>0&&streams.size()<900){
            var node=tiles.get(index++);
            var face=node.face();var n=face.normal();var q=face.solid();
            if(n.y<0)continue;
            int seed=mix(q.x()*73856093^q.y()*19349663^q.z()*83492791);
            if(index!=1&&seed%(n.y==0?15:node.path()<12?30:49)!=0)continue;
            Vec3 at=new Vec3(face.x()+n.x*.034,face.y()+n.y*.034,face.z()+n.z*.034);
            if(!mc.level.hasChunkAt(BlockPos.containing(at)))continue;
            room--;
            double height=min(38,6+.67*sweep.maxRange())*(.37+.63*((seed>>>7)&255)/255.);
            var end=SurfaceProbe.ray(mc.level,mc.player,at,at.add(0,height,0));
            height=min(height,end.getLocation().y-at.y-.025);
            if(height<.28)continue;
            boolean wet=sweep.material.submerged.contains(BlockPos.containing(at).asLong());
            streams.add(new Strand(at,node.path(),seed,height,n.x,n.z,wet));
        }
        while(waterIndex<sweep.water.size()&&room>0&&streams.size()<900){
            var at=sweep.water.get(waterIndex++);
            int seed=mix(BlockPos.containing(at).hashCode());
            if(seed%11!=0||!mc.level.hasChunkAt(BlockPos.containing(at)))continue;
            room--;
            var end=SurfaceProbe.ray(mc.level,mc.player,at,at.add(0,9+seed%15,0));
            double gap=end.getLocation().y-at.y-.025;
            if(gap>.25)streams.add(new Strand(at,at.distanceTo(sweep.origin),seed,gap,0,0,true));
        }
    }

    /** 一次批绘，横截面由视线与竖轴确定，中心及触点固定在世界空间。 */
    void draw(SurfaceSweep s,double t,Matrix4f m,Vec3 view,RenderLevelStageEvent event,
              ProjectionSettings c,double opacity){
        double range=s.maxRange(), contact=s.contactAt(t);
        int quality=c.quality.ordinal();
        int budget=min(c.scanVertexBudget,2400+quality*2500);
        var program=Road.program;
        var old=RenderSystem.getShader();
        var out=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,program==null?DefaultVertexFormat.POSITION_COLOR:DefaultVertexFormat.POSITION_TEX_COLOR);
        double master=min(1,c.scanBrightness*c.scanOpacity)*opacity*(1-ease(s.afterglow(t)/max(12,c.scanWaveFade+6)));
        for(var beam:streams){
            if(budget<16)break;
            int hash=beam.seed;
            if(beam.path>range || hash%5>quality+1 || c.scanVisualDensity==1&&(hash&1)==1)continue;
            Vec3 p=beam.foot;
            double dx=view.x-p.x,dz=view.z-p.z,dist=hypot(dx,dz);
            if(dist<.8||dist>range+96)continue;
            double len=beam.height;
            double hit=24+beam.path/(1.48*s.speed)+((hash>>>9)%15)*.78;
            double span=9+hash%11, elapsed=t-hit;
            if(elapsed < -span||elapsed>23)continue;
            double age=clamp(1+elapsed/span,0.,1.);
            double bottom=len*(1-age*age*(1.55-.55*age));
            double top=min(len,bottom+len*(.35+.64*((hash>>>11)%100)/100.)*ease(age*4))*(1-ease(elapsed/19));
            if(top-bottom<.012||!event.getFrustum().isVisible(new AABB(p.x-1,p.y+bottom,p.z-1,p.x+1,p.y+top,p.z+1)))continue;
            double width=(.14+.53*pow((hash%211)/210.,2))*clamp(c.scanWaveWidth/.85,.5,2.);
            double alpha=master*ease(age*6)*ease((dist-.8)/2.8)*(1-ease(elapsed/21))*(1-.65*ease((dist-36)/72));
            if(alpha<.008)continue;
            Vec3 side=new Vec3(dz/dist,0,-dx/dist);
            int rgb=beam.wet?0x3597ff:c.scanWaveColor;
            Vec3 base=p.add(0,bottom,0);
            Vec3 height=new Vec3(0,top-bottom,0);
            strip(out,m,base,side.scale(width),height,rgb,alpha,hash%128);
            budget-=4;
            // 分叉支流滞后抵达，远景和低画质保留主体。无着色器时仍显示分段下落。
            if(dist<48&&quality>0&&hash%3!=0){
                var offset=side.scale(width*((hash&1)==0?.87:-.82));
                strip(out,m,base.add(offset).add(height.scale(.11)),side.scale(width*.24),
                        height.scale(.56),0x9cfff1,alpha*.84,hash%71);
                budget-=4;
            }
            if(elapsed>=0&&contact>=beam.path&&c.scanGrid){
                double l=.1+.35*ease(elapsed/4);
                Vec3 tangent=new Vec3(beam.nz,0,-beam.nx);
                var wall=beam.nx!=0||beam.nz!=0;
                var cross=wall?tangent.scale(.19):new Vec3(.23,0,0);
                var along=wall?new Vec3(0,l,0):new Vec3(0,0,l);
                strip(out,m,p.subtract(along.scale(.45)),cross,along,beam.wet?0x76eaff:c.scanGridColor,
                        min(1,alpha*c.scanGridAlpha*3),hash%121);
                budget-=4;
            }
        }
        var mesh=out.build();if(mesh==null)return;
        try{
            RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.disableCull();
            if(program!=null){
                program.getUniform("Field").set((float)t,0f,0f,(float)range);
                program.getUniform("Style").set(1f,1f,1f,1f);
                RenderSystem.setShader(()->program);
            }else RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(mesh);
        }finally{
            RenderSystem.depthMask(true);RenderSystem.enableCull();RenderSystem.disableBlend();RenderSystem.setShader(()->old);
        }
    }
    private static double ease(double t){double u=clamp(t,0.,1.);return u*u*(3-2*u);}
    private static void strip(BufferBuilder out,Matrix4f m,Vec3 base,Vec3 side,Vec3 axis,int rgb,double alpha,int key){
        for(int i=0;i<4;i++){
            int x=(i==1||i==2)?1:-1,y=i>>1;
            var v=out.addVertex(m,(float)(base.x+x*side.x+y*axis.x),(float)(base.y+y*axis.y),(float)(base.z+x*side.z+y*axis.z));
            if(Road.program!=null)v.setUv(x,key+.98f*y);
            v.setColor(((int)(255*clamp(alpha*(Road.program==null?.65*(1-y):1),0.,1.))<<24)|(rgb&0xffffff));
        }
    }
}
