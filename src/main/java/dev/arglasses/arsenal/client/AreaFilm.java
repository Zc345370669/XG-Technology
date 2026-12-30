package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.GameRenderer;
import java.util.concurrent.*;
import dev.arglasses.arsenal.ArsenalConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import java.util.*;

/** Camera-independent world-space patches. Never request a missing chunk. */
public final class AreaFilm {
    record Key(BlockPos center,int radius){}
    record Strip(float x,float z,float y,float end,boolean edge,float to){}
    static final class Tile {
        final int x,z;
        long stamp=-1;
        VertexBuffer gpu;
        int vertices;
        List<Strip> committed;
        net.minecraft.world.phys.AABB bounds;
        CompletableFuture<List<Strip>> job;
        boolean dirty=true;
        void close(){
            if(job!=null)job.cancel(false);
            job=null;committed=null;
            if(gpu!=null){gpu.close();gpu=null;total-=vertices;vertices=0;released++;}
            dirty=true;
        }
        Tile(int x,int z){this.x=x;this.z=z;}
    }
    private static final Map<Key,AreaFilm> cache=new LinkedHashMap<>();
    private static ClientLevel world;
    static void reset(){world=null;cache.values().forEach(AreaFilm::close);cache.clear();last=-1;}
    private static final ThreadPoolExecutor pool=new ThreadPoolExecutor(1,1,5,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(24),r->{Thread t=new Thread(r,"XG terrain merge");t.setDaemon(true);return t;});
    static {pool.allowCoreThreadTimeOut(true);}
    static int total,uploads,draws,released,changes,uploadsLeft;
    static long sampleNs,uploadNs,hits,visits,unchanged,modelNs,models;
    private static final int MAX_VERTICES=1_500_000;
    public static void changed(ClientLevel level, BlockPos p){
        if(level!=world || cache.isEmpty())return;
        int x=p.getX()&~15,z=p.getZ()&~15;
        for(var f:cache.values()){
            Tile tile=f.index.get(BlockPos.asLong(x,0,z));
            if(tile!=null&&!tile.dirty){tile.dirty=true;changes++;}
        }
    }
    private final Map<Long,Tile> index=new HashMap<>();
    private void close(){tiles.forEach(Tile::close);}
    private static void report(){
        if(Boolean.getBoolean("arglasses.arsenalFieldQa") && uploads>0)
            com.mojang.logging.LogUtils.getLogger().info("CP5 vertices={} uploads={} draws={} released={} invalidations={} sampleUs={} uploadUs={} cached={} visits={} unchanged={} modelCalls={} modelUs={}",total,uploads,draws,released,changes,sampleNs/1000,uploadNs/1000,hits,visits,unchanged,models,modelNs/1000);
    }
    private static long last=-1;
    private static int remaining;
    private long used;
    private static long epoch;

    private final ArrayList<Tile> tiles=new ArrayList<>();
    static void clean(ClientLevel level,long now,boolean idle){
        if(world!=level){reset();world=level;}
        if(idle && !cache.isEmpty() && cache.values().stream().allMatch(f->epoch-f.used>3)){reset();report();world=level;}
        if(last!=now){
            last=now;epoch++;
            remaining=switch(ArsenalConfig.QUALITY.get()){case PERFORMANCE->3;case BALANCED->7;case QUALITY->12;};
            int fps=net.minecraft.client.Minecraft.getInstance().getFps();
            if(fps>0&&fps<24) remaining=Math.min(remaining,4);
            uploadsLeft=remaining;
            boolean evicted=cache.values().removeIf(f->{if(epoch-f.used<=3)return false;f.close();return true;});
            if((evicted && cache.isEmpty()) || (!idle&&now%20==0))report();
        }
    }
    private final boolean open;
    AreaFilm(Key k){
        var p=k.center;int r=k.radius;
        open=world.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ())<=p.getY()+1;
        for(int x=(p.getX()-r)&~15;x<=p.getX()+r;x+=16)
            for(int z=(p.getZ()-r)&~15;z<=p.getZ()+r;z+=16)
                if(p.distToCenterSqr(x+8,p.getY(),z+8)<(r+13.)*(r+13.))tiles.add(new Tile(x,z));
        for(Tile t:tiles)index.put(BlockPos.asLong(t.x,0,t.z),t);
        tiles.sort(Comparator.comparingDouble(t->p.distToCenterSqr(t.x+8,p.getY(),t.z+8)));
    }
    private static float surface(BlockPos.MutableBlockPos pos,int x,int z,int y,List<Strip> lines,boolean rim){
        pos.set(x,y,z);
        var s=world.getBlockState(pos);
        var shape=s.getCollisionShape(world,pos);
        double h=shape.isEmpty()?0:shape.max(net.minecraft.core.Direction.Axis.Y);
        if(!s.getFluidState().isEmpty())h=Math.max(h,s.getFluidState().getOwnHeight());
        if(h==0 || !world.getBlockState(pos.move(0,1,0)).getCollisionShape(world,pos).isEmpty())return Float.NaN;
        if(s.getBlock() instanceof net.minecraft.world.level.block.StairBlock && s.getFluidState().isEmpty()){
            // Sample the four actual tread quadrants, including inner and outer corners.
            var pieces=shape.toAabbs();
            for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++){
                double u=.25+.5*dx,v=.25+.5*dz,top=0;
                for(var b:pieces)if(b.minX<=u&&u<b.maxX&&b.minZ<=v&&v<b.maxZ)top=Math.max(top,b.maxY);
                float left=x+.5f*dx,near=z+.5f*dz;
                if(top>0)lines.add(new Strip(left,near,(float)(y+top+.034),left+.5f,rim,near+.5f));
            }
            return Float.NEGATIVE_INFINITY;
        }
        return (float)(y+h+.034);
    }
    private void sample(Tile t,Key k){
        var lines=new ArrayList<Strip>();t.stamp=last;
        int cx=k.center.getX(),cz=k.center.getZ(),cy=k.center.getY(),r=k.radius;
        var pos=new BlockPos.MutableBlockPos();
        for(int z=t.z;z<t.z+16;z++){
            float prev=Float.NaN; int start=0;boolean edge=false;
            for(int x=t.x;x<=t.x+16;x++){
                int d=(x-cx)*(x-cx)+(z-cz)*(z-cz);
                boolean rim=d>(r-1)*(r-1);
                float h=Float.NaN;
                if(x<t.x+16 && d<=r*r){
                    int top=world.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1;
                    if(open || top==cy)h=surface(pos,x,z,top,lines,rim);
                    if(Float.isNaN(h)){
                        for(int j=0;j<=4 && Float.isNaN(h);j++)
                            h=surface(pos,x,z,cy+((j&1)==0?j/2:-(j+1)/2),lines,rim);
                    }
                }
                if(prev!=h || edge!=rim){
                    if(Float.isFinite(prev))lines.add(new Strip(start,z,prev,x,edge,z+1));
                    start=x;prev=h;edge=rim;
                }
            }
        }
    
        t.dirty=false;
        t.job=CompletableFuture.supplyAsync(()->merge(lines),pool);
    }
    // Only immutable surface data crosses the thread boundary.
    private static List<Strip> merge(List<Strip> lines){
        var result=new ArrayList<Strip>();
        var previous=new HashMap<Integer,Integer>();
        for(var row:lines){
            if(row.to-row.z<1){result.add(row);continue;}
            int key=((int)row.x&15)*32+(int)(row.end-row.x);
            Integer i=previous.get(key);
            if(i!=null){
                Strip a=result.get(i);
                if(a.to==row.z && a.edge==row.edge && a.y==row.y){
                    result.set(i,new Strip(a.x,a.z,a.y,a.end,a.edge,row.to));continue;
                }
            }
            previous.put(key,result.size());result.add(row);
        }
        return result;
    }
    private static void upload(Tile t){
        List<Strip> data=t.job.join();t.job=null;
        if(data.equals(t.committed)){unchanged++;return;}
        int size=data.size()*6;
        if(size+total-t.vertices>MAX_VERTICES){t.dirty=true;return;}
        t.committed=data;total+=size-t.vertices;t.vertices=size;
        if(size==0){if(t.gpu!=null){t.gpu.close();t.gpu=null;released++;}return;}
        float low=Float.POSITIVE_INFINITY,high=Float.NEGATIVE_INFINITY;
        for(var strip:data){low=Math.min(low,strip.y);high=Math.max(high,strip.y);}
        t.bounds=new net.minecraft.world.phys.AABB(t.x,low-.1,t.z,t.x+16,high+.1,t.z+16);
        try(var bytes=new ByteBufferBuilder(size*16)){
            var b=new BufferBuilder(bytes,VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR);
            Matrix4f identity=new Matrix4f();
            for(var s:data)ArsenalRenderer.quad(b,identity,s.x,s.y,s.z,s.end,s.y,s.z,s.end,s.y,s.to,s.x,s.y,s.to,s.edge?0xad64edff:0x3821cce9);
            if(t.gpu==null)t.gpu=new VertexBuffer(VertexBuffer.Usage.STATIC);
            t.gpu.bind();t.gpu.upload(b.buildOrThrow());uploads++;
        }
    }
    static void draw(ClientLevel level,BlockPos p,int r,Vec3 cam,net.minecraft.client.renderer.culling.Frustum frustum,Matrix4f m){
        if(r<1||r>512||cam.distanceTo(Vec3.atCenterOf(p))>ArsenalConfig.MARKERS.get()+r||!level.hasChunkAt(p))return;
        var key=new Key(p.immutable(),r);
        var f=cache.computeIfAbsent(key,AreaFilm::new);
        f.used=epoch;
        Matrix4f view=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(m);
        RenderSystem.enableDepthTest();RenderSystem.depthMask(false);
        RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.disableCull();
        var shader=GameRenderer.getPositionColorShader();
        boolean bound=false;
        try{
            for(var t:f.tiles){
                if(!level.hasChunk(t.x>>4,t.z>>4)){
                    if(t.gpu!=null||t.job!=null||t.committed!=null)t.close();
                    t.dirty=true;continue;
                }
                visits++;
                if(t.committed!=null&&!t.dirty&&t.job==null)hits++;
                if(t.job!=null&&t.job.isDone()&&uploadsLeft>0){
                    long begin=System.nanoTime();
                    upload(t);uploadsLeft--;uploadNs+=System.nanoTime()-begin;
                }
                if(t.dirty&&t.job==null&&remaining>0&&(t.stamp<0||last-t.stamp>=3)&&pool.getQueue().remainingCapacity()>0){
                    long start=System.nanoTime();f.sample(t,key);sampleNs+=System.nanoTime()-start;remaining--;
                }
                if(t.gpu!=null && frustum.isVisible(t.bounds)){
                    // All slices of this camera share exactly one view, projection and material.
                    if(!bound){
                        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES,view,RenderSystem.getProjectionMatrix(),
                                net.minecraft.client.Minecraft.getInstance().getWindow());
                        shader.apply();bound=true;
                    }
                    t.gpu.bind();t.gpu.draw();draws++;
                }
            }
        } finally {if(bound)shader.clear();VertexBuffer.unbind();RenderSystem.enableCull();RenderSystem.disableBlend();RenderSystem.depthMask(true);}
    }
}
