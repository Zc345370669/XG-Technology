package dev.arglasses.sandbox;

import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import java.util.*;
import static dev.arglasses.arsenal.ArsenalConfig.*;
import static java.lang.Math.*;
import static dev.arglasses.sandbox.TableScene.*;

/**
 * 共享路面和下降扫描带的材质。横向 UV 固定在 [-1,1]，纵向按三维弧长累计。
 * 工作线程只读取已冻结的碰撞快照。缓冲的创建、回收和绘制都在客户端渲染线程。
 */
public final class Road {
    public static ShaderInstance program;
    record Row(Vec3[] points,float arc){}
    static final int LANES=8;
    static Batch active,old;
    static int uploads;
    

    /** 横向逐段检验支撑和净空。转角内缘不得越过曲率中心。 */
    static List<Row> build(Trail.Snapshot map,List<Vec3> path){
        int n=path.size();
        if(n<2)return List.of();
        double[][] spans=new double[n][2];
        Vec3[] normals=new Vec3[n];
        float[] arc=new float[n];
        Vec3 last=new Vec3(1,0,0);
        for(int i=0;i<n;i++){
            var p=path.get(i);
            var a=path.get(max(i-1,0));var b=path.get(min(i+1,n-1));
            var v=b.subtract(a);
            if(v.horizontalDistance()>.0001)last=new Vec3(-v.z,0,v.x).normalize();
            normals[i]=last;
            if(i>0)arc[i]=arc[i-1]+(float)p.distanceTo(a);
            double turn=p.subtract(a).normalize().cross(b.subtract(p).normalize()).y;
            for(int j=0;j<2;j++){
                int sign=j*2-1;
                double extent=map.widthLimit;
                if(turn*sign<-.001)extent=min(extent,max(.055,.42*v.horizontalDistance()/abs(turn)));
                int probes=(int)ceil(extent/.06);
                for(int k=1;k<=probes;k++){
                    double w=extent*k/probes;
                    var q=p.add(last.scale(w*sign));
                    if(!map.clear(q.x-.025,q.y+.018,q.z-.025,q.x+.025,q.y+.16,q.z+.025))break;
                    if(map.kind==0&&!map.climb(p)&&!map.wet(p)&&!map.jumps.contains(p)){
                        double ground=map.touch(q,p.y+.012,.028);
                        if(!Double.isFinite(ground)||p.y-ground>1.03)break;
                    }
                    spans[i][j]=w;
                }
            }
        }
        // 双向限速，经过窄口时在前后数个截面内缓慢过渡。
        for(int dir:new int[]{1,-1})for(int i=dir>0?1:n-2;i>=0&&i<n;i+=dir)
            for(int j=0;j<2;j++)spans[i][j]=min(spans[i][j],spans[i-dir][j]+.62*abs(arc[i]-arc[i-dir]));
        var rows=new ArrayList<Row>();
        for(int i=0;i<n;i++){
            Vec3[] row=new Vec3[LANES+1];var p=path.get(i);
            for(int k=0;k<=LANES;k++){
                double u=k*2./LANES-1;
                var q=p.add(normals[i].scale(spans[i][u<0?0:1]*u));
                double offset=map.kind==0?.045:.32;
                if(map.kind==0&&u!=0&&!map.jumps.contains(p)){
                    double ground=map.touch(q,p.y+.012,.028);
                    if(abs(ground-p.y)<.14)offset+=max(-.032,ground-p.y);
                }
                row[k]=q.add(0,offset,0);
            }
            rows.add(new Row(row,arc[i]));
        }
        // 两侧各采样带独立抬升。仅圆滑台阶的下凹折角，不压低峰顶或跨越断路。
        // 以未经修改的原截面为输入，避免正向遍历把高度偏差传给下一段。
        if(map.kind==0)for(int lane=0;lane<=LANES;lane++){
            double previous=rows.getFirst().points[lane].y;
            for(int i=1;i<n-1;i++){
                var row=rows.get(i);
                var q=row.points[lane];
                double lift=min(.092,(previous+rows.get(i+1).points[lane].y-2*q.y)*.24);
                previous=q.y;
                if(lift<.002||map.jumps.contains(path.get(i))||map.wet(q)||map.climb(q))continue;
                if(map.clear(q.x-.032,q.y,q.z-.032,q.x+.032,q.y+lift+.05,q.z+.032))
                    row.points[lane]=q.add(0,lift,0);
            }
        }
        return rows;
    }
    static final class Segment {
        final int start,end;
        final Vec3 origin;
        final AABB box;
        VertexBuffer buffer;
        Segment(List<Row> rows,int first,int stop){
            start=first;end=stop;origin=rows.get(first).points[4];
            AABB b=new AABB(origin,origin);
            for(int i=first;i<=stop;i++)b=b.minmax(new AABB(rows.get(i).points[4],rows.get(i).points[4]));
            box=b.inflate(2);
        }
        void vertex(BufferBuilder b,Row r,int lane){
            Vec3 p=r.points[lane].subtract(origin);
            b.addVertex((float)p.x,(float)p.y,(float)p.z).setUv(lane*.25f-1,r.arc).setColor(0xff000000|NAV_RGB.get());
        }
        void upload(List<Row> rows,boolean coarse){
            try(var heap=new ByteBufferBuilder(65536)){
                var b=new BufferBuilder(heap,VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                for(int i=start;i<end;){
                    var a=rows.get(i);
                    int next=i+1;
                    // 仅合并近似共面的截面，台阶和弯道不按固定步长跳点。
                    while(next<end&&next-i<(coarse?6:3)){
                        var test=rows.get(next);var finish=rows.get(next+1);
                        if(finish.arc-a.arc>.5||finish.arc<=a.arc)break;
                        double t=(test.arc-a.arc)/(finish.arc-a.arc);
                        if(test.points[0].distanceToSqr(a.points[0].lerp(finish.points[0],t))>.00006||
                           test.points[8].distanceToSqr(a.points[8].lerp(finish.points[8],t))>.00006||
                           test.points[4].distanceToSqr(a.points[4].lerp(finish.points[4],t))>.00003)break;
                        next++;
                    }
                    var c=rows.get(next);i=next;
                    for(int k=0;k<LANES;k++){
                        vertex(b,a,k);vertex(b,a,k+1);vertex(b,c,k+1);vertex(b,c,k);
                    }
                }
                buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);buffer.bind();buffer.upload(b.buildOrThrow());uploads++;
            }
        }
    }
    static class Batch{
        final List<Row> rows;
        final List<Segment> segments=new ArrayList<>();
        int born=Trail.clock,retired;float passed;
        Batch(List<Row> r){
            rows=r;
            for(int i=0;i+1<r.size();i+=48)segments.add(new Segment(r,i,min(i+48,r.size()-1)));
        }
        void close(){for(var seg:segments)if(seg.buffer!=null)seg.buffer.close();}
    }
    static void clear(){
        if(old!=null)old.close();if(active!=null)active.close();
        old=active=null;
    }
    static void retire(){
        if(active==null)return;
        if(old!=null)old.close();
        old=active;active=null;old.retired=Trail.clock;
    }
    /**
     * 新旧截面完全相同时沿用现有显存。替换时最多保留一份短时淡出的旧路线。
     * @param rows 后台规划产生的截面序列，空表表示未找到可绘制路段
     */
    static void install(List<Row> rows){
        if(active!=null&&rows.size()==active.rows.size()&&!rows.isEmpty()&&rows.getFirst().points[4].equals(active.rows.getFirst().points[4])
                &&rows.getLast().points[4].equals(active.rows.getLast().points[4])&&Trail.path.size()==rows.size()&&
                java.util.stream.IntStream.range(0,rows.size()).allMatch(i->Arrays.equals(rows.get(i).points,active.rows.get(i).points)))return;
        retire();
        if(!rows.isEmpty()){active=new Batch(rows);dev.arglasses.ui.OpticAudio.play(old==null?"route":"replan");}
    }
    static void tick(){
        if(old!=null&&Trail.clock-old.retired>=10){old.close();old=null;}
        if(active!=null&&!Trail.path.isEmpty()){
            int i=max(0,active.rows.size()-Trail.path.size());i=min(i,active.rows.size()-1);
            active.passed=active.rows.get(i).arc;
        }
    }
    static void draw(RenderLevelStageEvent e,double t){
        if(active==null&&old==null)return;
        var prev=RenderSystem.getShader();
        try{
            RenderSystem.enableDepthTest();RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);RenderSystem.disableCull();
            if(old!=null)render(old,e,t,1-transition((t-old.retired)/10));
            if(active!=null)render(active,e,t,Trail.arrived?1-transition((t-Trail.changedAt)/15):1);
        }finally{
            VertexBuffer.unbind();RenderSystem.depthMask(true);RenderSystem.enableCull();RenderSystem.disableBlend();RenderSystem.setShader(()->prev);
        }
    }
    static double transition(double v){double x=clamp(v,0.,1.);return x*x*(3-2*x);}
    static void render(Batch b,RenderLevelStageEvent e,double t,double fade){
        var eye=e.getCamera().getPosition();
        if(fade<=0||NAV_ALPHA.get()==0)return;
        double duration=max(0,(b==old?b.retired:t)-b.born);
        float reveal=(float)(duration*(.56+2.85*transition(duration/11)));
        int range=NAV_RANGE.get();if(mc.player.isPassenger())range+=(int)min(48,mc.player.getDeltaMovement().length()*20);
        int budget=quality==0?2:4;
        if(mc.player.hurtTime>0)fade*=.48;
        if(program==null){
            var out=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
            for(int i=1;i<b.rows.size();i++){
                var a=b.rows.get(i-1);var c=b.rows.get(i);if(c.arc>reveal)break;
                if(c.arc<b.passed||c.points[4].distanceToSqr(eye)>range*range)continue;
                for(int k=0;k<8;k++)Trail.quad(out,e.getPoseStack().last().pose(),a.points[k].subtract(eye),a.points[k+1].subtract(eye),
                    c.points[k+1].subtract(eye),c.points[k].subtract(eye),NAV_RGB.get(),fade*(k==0||k==7?.72:NAV_ALPHA.get()));
            }
            var mesh=out.build();if(mesh!=null){RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);BufferUploader.drawWithShader(mesh);}
            return;
        }
        program.getUniform("Field").set((float)(t*.062*NAV_SPEED.get()),reveal,b.passed,(float)range);
        program.getUniform("Style").set(NAV_ALPHA.get().floatValue(),NAV_LIGHT.get().floatValue(),(float)fade,-(float)Trail.style);
        var mat=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(e.getPoseStack().last().pose());
        for(var seg:b.segments){
            if(b.rows.get(seg.start).arc>reveal+1||b.rows.get(seg.end).arc<b.passed-2||!e.getFrustum().isVisible(seg.box))continue;
            if(seg.buffer==null){if(b==old||budget--<=0)continue;seg.upload(b.rows,quality==0||seg.origin.distanceToSqr(eye)>196);}
            var v=seg.origin.subtract(eye);seg.buffer.bind();
            seg.buffer.drawWithShader(new Matrix4f(mat).translate((float)v.x,(float)v.y,(float)v.z),RenderSystem.getProjectionMatrix(),program);
        }
    }
}
