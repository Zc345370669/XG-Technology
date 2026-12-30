package dev.arglasses.sandbox;

import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import com.mojang.blaze3d.vertex.*;
import dev.arglasses.client.map.MapAtlas;

/** Render thread owns world, baked-model access, VBOs and eviction. Workers see primitive snapshots only. */
final class Relief {
    record Key(int x,int z,int lod,int bottom,int ceiling,Archive.Frame frame){}
    record Face(int side,int[] vertices,boolean tint){}
    record Style(String block,boolean solid,int tint,float minU,float minV,float maxU,float maxV,List<Face> faces){}
    record Section(Key key,short[] data,Style[] styles,int columns,boolean historical){}
    record Mesh(float[] vertices,int[] heights,String[] blocks,int min,int max){}
    static final class Tile {
        VertexBuffer gpu;
        Future<Mesh> job;
        boolean dirty=true,old;
        int count,columns,nextColumns;
        boolean nextOld;
        int[] heights;float[] geometry;String[] blocks;
        long used,refresh;
        int low,high;
        void close(){
            if(job!=null)job.cancel(true);
            if(gpu!=null){gpu.close();total-=count;released++;}
        }
    }
    static final Map<Key,Tile> tiles=new LinkedHashMap<>(512,.75f,true);
    static final Map<BlockState,Style> styles=new IdentityHashMap<>();
    static final ThreadPoolExecutor jobs=new ThreadPoolExecutor(1,2,12,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(12),r->{Thread t=new Thread(r,"XG relief");t.setDaemon(true);return t;});
    static { jobs.allowCoreThreadTimeOut(true); }
    static boolean boosted;
    static int total,uploaded,hits,released,reads,uploads,invalidated;
    static long nanos,epoch,deadline;
    static ClientLevel world;
    static final int LIMIT=1800000;
    static void reset(){
        for(Tile t:tiles.values())t.close();
        jobs.getQueue().clear();tiles.clear();styles.clear();world=null;
    }
    static void begin(ClientLevel level,int budget){
        if(world!=level){reset();world=level;}
        epoch++; boosted=false;reads=budget; uploads=budget;
        deadline=System.nanoTime()+budget*1100000L;
        var it=tiles.values().iterator();
        while(it.hasNext()){
            Tile t=it.next();
            if(tiles.size()<=1950+TableScene.rank*400 && total<=LIMIT+TableScene.rank*250000 && epoch-t.used<90)break;
            t.close();it.remove();
        }
    }
    static void grantCoarse(){
        // The same absolute frame deadline applies. Spare work slots can service small LOD pages.
        if(!boosted){boosted=true;uploads+=6;reads+=6;}
    }
    static void update(Set<Long> chunks){
        for(var e:tiles.entrySet()){
            Key k=e.getKey();
            if(k.frame!=null||!chunks.contains(net.minecraft.world.level.ChunkPos.asLong(k.x,k.z)))continue;
            Tile t=e.getValue();
            if(!t.dirty)invalidated++;
            t.dirty=true;
            t.refresh=Math.min(t.refresh,epoch+2);
        }
    }
    static void changed(int x,int z,boolean unload){
        var it=tiles.entrySet().iterator();
        while(it.hasNext()){
            var e=it.next();var k=e.getKey();
            if(k.frame==null&&k.x==x && k.z==z){
                if(unload){e.getValue().close();it.remove();}
                else {e.getValue().dirty=true;invalidated++;}
            }
        }
    }
    static Tile request(Key k,boolean allowWork){
        var t=tiles.get(k);
        if(t==null){
            if(!allowWork||reads<=0||System.nanoTime()>deadline||jobs.getQueue().remainingCapacity()<1)return null;
            t=new Tile();tiles.put(k,t);
        }
        t.used=epoch;
        if(allowWork && t.job!=null && t.job.isDone() && uploads>0 && System.nanoTime()<deadline){
            long start=System.nanoTime();
            try{
                Mesh m=t.job.get();float[] v=m.vertices;
                // 局部重采样可能只改了完全遮挡的内部块。复用完全相同的可见网格，
                // 但仍更新剖切、历史状态和高度数据，不能仅按散列相等判断。
                // 颜色按 ARGB 原始位存入浮点槽，不能把不同 NaN 位型视作同色。
                boolean same=t.geometry!=null&&t.geometry.length==v.length;
                for(int i=0;same&&i<v.length;i++)same=Float.floatToRawIntBits(v[i])==Float.floatToRawIntBits(t.geometry[i]);
                VertexBuffer fresh=null;
                if(!same){
                if(v.length>0){
                    try(ByteBufferBuilder bytes=new ByteBufferBuilder(v.length*4)){
                        BufferBuilder out=new BufferBuilder(bytes,VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                        for(int i=0;i<v.length;i+=6)out.addVertex(v[i],v[i+1],v[i+2]).setUv(v[i+3],v[i+4]).setColor(Float.floatToRawIntBits(v[i+5]));
                        fresh=new VertexBuffer(VertexBuffer.Usage.STATIC);
                        fresh.bind();fresh.upload(out.buildOrThrow());VertexBuffer.unbind();
                    }catch(RuntimeException ex){if(fresh!=null)fresh.close();VertexBuffer.unbind();throw ex;}
                }
                if(t.gpu!=null){t.gpu.close();released++;}
                total+=v.length/6-t.count;t.count=v.length/6;t.gpu=fresh;
                }else hits++;
                t.blocks=m.blocks;t.geometry=m.vertices;t.heights=m.heights;t.low=m.min;t.high=m.max;t.columns=t.nextColumns;t.old=t.nextOld;
                if(!same)uploaded++;
            }catch(Exception ex){t.dirty=true;t.refresh=epoch+60;}
            finally{t.job=null;uploads--;nanos+=System.nanoTime()-start;}
        }else if(t.gpu!=null)hits++;
        if(allowWork && t.job==null && reads>0 && (t.dirty || t.old && k.frame==null && epoch>=t.refresh)
            && epoch>=t.refresh && jobs.getQueue().remainingCapacity()>0 && System.nanoTime()<deadline){
            reads--;
            Section snap=snapshot(k);
            t.dirty=false;t.refresh=epoch+(snap==null?80:4);
            if(snap!=null){
                t.nextColumns=snap.columns;t.nextOld=snap.historical;
                if(snap.historical)t.refresh=epoch+300;
                t.job=jobs.submit(()->mesh(snap));
            }else t.old=true;
        }
        return t;
    }
    static Style style(BlockState state,BlockPos pos){
        var cached=styles.get(state);
        if(cached!=null)return cached;
        var mc=Minecraft.getInstance();
        ArrayList<Face> faces=new ArrayList<>();
        try{
            var model=mc.getBlockRenderer().getBlockModel(state);
            TextureAtlasSprite tex=model.getParticleIcon();
            int tint=world.hasChunkAt(pos)?mc.getBlockColors().getColor(state,world,pos,0):-1;
            if(state.liquid()){
                tex=mc.getBlockRenderer().getBlockModel(Blocks.WHITE_CONCRETE.defaultBlockState()).getParticleIcon();
                tint=state.is(Blocks.WATER)?0x368eca:0xff7b20;
            }else{
                var rand=RandomSource.create(42);
                for(int dir=0;dir<=6;dir++){
                    rand.setSeed(42);
                    for(var q:model.getQuads(state,dir==6?null:Direction.values()[dir],rand)){
                        if(q.getVertices().length==32 && faces.size()<96)faces.add(new Face(dir,q.getVertices().clone(),q.isTinted()));
                    }
                }
            }
            Style s=new Style(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),state.canOcclude() && state.isCollisionShapeFullBlock(world,pos),tint,
                tex.getU0(),tex.getV0(),tex.getU1(),tex.getV1(),List.copyOf(faces));
            styles.put(state,s);return s;
        }catch(RuntimeException|LinkageError ex){
            if(state.is(Blocks.STONE))throw ex;
            Style fallback=style(Blocks.STONE.defaultBlockState(),pos);
            styles.put(state,fallback);return fallback;
        }
    }
    // One bounded client chunk. A missing chunk can only supply previously observed F8 surface cells.
    static Section snapshot(Key k){
        LevelChunk chunk=k.frame!=null?null:world.getChunkSource().getChunkNow(k.x,k.z);
        int height=k.ceiling-k.bottom+1;
        if(height<=0||height>4096)return null;
        int x=k.x*16,z=k.z*16;
        var pos=new BlockPos.MutableBlockPos();
        var palette=new ArrayList<Style>();palette.add(null);
        var ids=new IdentityHashMap<BlockState,Short>();
        short[] data=new short[256*height];
        int known=0;
        if(k.frame!=null){
            var page=k.frame.pages().get(MapAtlas.key(k.x,k.z));
            if(page==null)return null;
            for(int i=0;i<256;i++){
                int y=page.y()[i]-1;
                if(page.block()[i]==null||y<k.bottom||y>k.ceiling)continue;
                var rl=net.minecraft.resources.ResourceLocation.tryParse(page.block()[i]);
                if(rl==null)continue;
                var b=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(rl);
                if(b==Blocks.AIR)continue;
                data[(y-k.bottom)*256+i]=id(b.defaultBlockState(),pos.set(x+(i&15),y,z+(i>>4)),ids,palette);known++;
            }
        }else if(chunk==null){
            var atlas=MapAtlas.current();
            if(atlas==null||!atlas.ready())return null;
            for(int i=0;i<256;i++){
                var cell=atlas.tile(x+(i&15),z+(i>>4));
                if(cell==null||cell.legacy()||cell.y()<=k.bottom||cell.y()>k.ceiling+1)continue;
                var rl=net.minecraft.resources.ResourceLocation.tryParse(cell.block());
                if(rl==null)continue;
                var b=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(rl);
                if(b==Blocks.AIR)continue;
                var s=b.defaultBlockState();
                data[(cell.y()-1-k.bottom)*256+i]=id(s,pos.set(cell.x(),cell.y()-1,cell.z()),ids,palette);known++;
            }
            if(known==0)return null;
        }else{
            known=256;
            var sections=chunk.getSections();
            for(int si=sections.length-1;si>=0;si--){
                var part=sections[si];if(part.hasOnlyAir())continue;
                int y0=world.getMinBuildHeight()+16*si;
                for(int y=Math.min(y0+15,k.ceiling);y>=Math.max(y0,k.bottom);y--){
                    int row=(y-k.bottom)*256;
                    for(int i=0;i<256;i++){
                        BlockState s=part.getBlockState(i&15,y&15,i>>4);
                        if(s.isAir()||s.is(Desk.BLOCK.get()))continue;
                        data[row+i]=id(s,pos.set(x+(i&15),y,z+(i>>4)),ids,palette);
                    }
                }
            }
        }
        // Empty sky is never part of the mesh. Compact before queuing long-lived snapshots.
        int end=data.length;
        while(end>0&&data[end-1]==0)end--;
        end=(end+255)&~255;
        if(end+4096<data.length)data=Arrays.copyOf(data,end);
        return new Section(k,data,palette.toArray(Style[]::new),known,chunk==null);
    }
    static short id(BlockState s,BlockPos pos,IdentityHashMap<BlockState,Short> ids,List<Style> pal){
        Short i=ids.get(s);if(i!=null)return i;
        if(pal.size()>=32767)return 0;
        short n=(short)pal.size();pal.add(style(s,pos));ids.put(s,n);return n;
    }

    static final int[][] STEP={{0,-1,0},{0,1,0},{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
    static final int[][] FACES={{0,1,3,2},{4,5,7,6},{0,1,5,4},{2,3,7,6},{0,2,6,4},{1,3,7,5}};
    static final float[] SHADE={.54f,1,.78f,.84f,.67f,.74f,1};
    static int color(int rgb,int side){
        float f=SHADE[side];
        return 0xff000000|((int)(((rgb>>16)&255)*f)<<16)|((int)(((rgb>>8)&255)*f)<<8)|(int)((rgb&255)*f);
    }
    static final class Stream {
        float[] v=new float[6144];int size;
        void point(float x,float y,float z,float u,float w,int c){
            if(size==v.length)v=Arrays.copyOf(v,v.length*2);
            v[size++]=x;v[size++]=y;v[size++]=z;v[size++]=u;v[size++]=w;v[size++]=Float.intBitsToFloat(c);
        }
        void box(int side,int x,int y,int z,int dx,int dy,int dz,Style s){
            int i=0;
            for(int bits:FACES[side]){
                point(x+(bits&1)*dx,y+((bits>>2)&1)*dy,z+((bits>>1)&1)*dz,
                    i==1||i==2?s.maxU:s.minU,i>=2?s.minV:s.maxV,color(s.tint,side));i++;
            }
        }
    }
    static boolean hidden(Section s,int x,int y,int z,int side,short same){
        int[] d=STEP[side];x+=d[0];y+=d[1];z+=d[2];
        if(x<0||x>=16||z<0||z>=16||y<0||y*256>=s.data.length)return false;
        short next=s.data[y*256+z*16+x];
        return next!=0&&(s.styles[next].solid||next==same && s.styles[next].faces.isEmpty());
    }
    static Mesh mesh(Section s){
        Stream b=new Stream();Key k=s.key;
        int[] h=new int[256];Arrays.fill(h,Integer.MIN_VALUE);
        int lo=Integer.MAX_VALUE,hi=Integer.MIN_VALUE;
        int filled=0;
        for(int row=s.data.length-256;row>=0&&filled<256;row-=256){
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            for(int i=0;i<256;i++)if(h[i]==Integer.MIN_VALUE&&s.data[row+i]!=0){
                filled++;h[i]=k.bottom+(row>>8)+1;lo=Math.min(lo,h[i]);hi=Math.max(hi,h[i]);
            }
        }
        if(k.lod==0&&!s.historical){
            for(int i=0;i<s.data.length;i++){
                if((i&2047)==0&&Thread.currentThread().isInterrupted())throw new CancellationException();
                short n=s.data[i];if(n==0)continue;
                int x=i&15,z=(i>>4)&15,y=i>>8;
                Style mat=s.styles[n];
                if(mat.faces.isEmpty()){
                    for(int side=0;side<6;side++)if(!hidden(s,x,y,z,side,n))
                        b.box(side,x,y+k.bottom,z,1,1,1,mat);
                }else for(Face f:mat.faces){
                    if(f.side<6 && hidden(s,x,y,z,f.side,n))continue;
                    int[] a=f.vertices;
                    for(int p=0;p<32;p+=8)b.point(x+Float.intBitsToFloat(a[p]),k.bottom+y+Float.intBitsToFloat(a[p+1]),
                        z+Float.intBitsToFloat(a[p+2]),Float.intBitsToFloat(a[p+4]),Float.intBitsToFloat(a[p+5]),color(f.tint?mat.tint:-1,f.side));
                }
                if(b.size>6*48000)return mesh(new Section(new Key(k.x,k.z,1,k.bottom,k.ceiling,k.frame),s.data,s.styles,s.columns,false));
            }
        }else{
            int step=k.lod<=1||s.historical?1:k.lod==2?2:4;
            int[] top=new int[256];Arrays.fill(top,-1);
            for(int z=0;z<16;z+=step)for(int x=0;x<16;x+=step){
                int peak=-1;
                for(int dz=0;dz<step;dz++)for(int dx=0;dx<step;dx++){
                    int i=x+dx+16*(z+dz);
                    if(h[i]!=Integer.MIN_VALUE&&(peak<0||h[i]>h[peak]))peak=i;
                }
                top[x+16*z]=peak;
            }
            boolean[] used=new boolean[256];
            for(int z=0;z<16;z+=step)for(int x=0;x<16;x+=step){
                int i=x+16*z,peak=top[i];if(peak<0)continue;
                int y=h[peak];short n=s.data[(y-1-k.bottom)*256+peak];Style mat=s.styles[n];
                if(!used[i]){
                    int width=step;
                    while(x+width<16){
                        int q=top[i+width];
                        if(q<0||h[q]!=y||s.data[(y-1-k.bottom)*256+q]!=n)break;
                        used[i+width]=true;width+=step;
                    }
                    b.box(1,x,y-1,z,width,1,step,mat);
                }
                for(int side=2;side<6;side++){
                    int xx=x+STEP[side][0]*step,zz=z+STEP[side][2]*step;
                    int q=xx<0||zz<0||xx>=16||zz>=16?-1:top[zz*16+xx];
                    int bottom=q<0?(s.historical?y-1:k.bottom):h[q];
                    // Sample exposed strata instead of stretching foliage to the base of the tile.
                    for(int py=y;py>bottom;){
                        short material=s.data[(py-1-k.bottom)*256+peak];
                        int start=py-1;
                        while(start>bottom && s.data[(start-1-k.bottom)*256+peak]==material)start--;
                        if(material!=0)b.box(side,x,start,z,step,py-start,step,s.styles[material]);
                        py=start;
                    }
                }
            }
        }
        String[] blocks=new String[256];
        for(int i=0;i<256;i++)if(h[i]!=Integer.MIN_VALUE)blocks[i]=s.styles[s.data[(h[i]-1-k.bottom)*256+i]].block;
        return new Mesh(Arrays.copyOf(b.v,b.size),h,blocks,lo,hi);
    }
}
