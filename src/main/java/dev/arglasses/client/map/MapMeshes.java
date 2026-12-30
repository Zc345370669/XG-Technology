package dev.arglasses.client.map;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 区块网格异步生成。工作输入仅为冻结列；上一可用网格可在新修订生成时显示。 */
public final class MapMeshes {
    public record Cell(int x,int z,int step,int y,int material,int discovery,int rgb,int biome,boolean legacy,
                       List<MapAtlas.Facade> exterior) {}
    public record Chunk(List<List<Cell>> levels,long revision,long workNanos) {
        public List<Cell> level(int lod) { return levels.get(Math.clamp(lod,0,4)); }
    }

    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(48), task -> {
                var thread = new Thread(task,"ARGlasses terrain mesh");
                thread.setDaemon(true);
                return thread;
            });
    private record Pending(CompletableFuture<Chunk> done,Runnable task) {}
    private final MapGrid grid;
    private final LinkedHashMap<Long,Chunk> cache = new LinkedHashMap<>(32,.75f,true);
    private final LinkedHashMap<Long,Pending> pending = new LinkedHashMap<>();
    private int submissions;
    private long cycle;
    private double workMillis;
    private long sequence;

    MapMeshes(MapGrid grid) { this.grid = grid; }

    /** 完成回收、工作队列和每帧提交数量均有上限。 */
    public void begin(long now,int uploadBudget,int refreshMillis) {
        if (now>=cycle || now < cycle - 1_000_000_000L) {
            submissions=Math.clamp(uploadBudget,1,32);
            cycle=now + refreshMillis * 1_000_000L;
        }
        var jobs=pending.entrySet().iterator();
        while (jobs.hasNext()) {
            var entry=jobs.next();
            var task=entry.getValue().done();
            if (!task.isDone()) continue;
            jobs.remove();
            if (task.isCompletedExceptionally() || task.isCancelled()) continue;
            var mesh=task.join();
            cache.put(entry.getKey(),mesh);
            workMillis += (mesh.workNanos()/1e6 - workMillis)*.09;
            sequence++;
        }
        while (cache.size()>384) cache.pollFirstEntry();
    }

    public Chunk get(int cx,int cz) {
        long key=MapAtlas.key(cx,cz);
        long revision=grid.revision(cx,cz);
        if (revision==0) return null;
        var previous=cache.get(key);
        if (previous != null && previous.revision()==revision) return previous;
        if (submissions<=0 || pending.size()>=36 || pending.containsKey(key) || WORK.getQueue().remainingCapacity()==0)
            return previous;
        var snapshot=grid.chunk(cx,cz);
        if(snapshot==null) return previous;
        submissions--;
        var result=new CompletableFuture<Chunk>();
        Runnable task=() -> {
            if (result.isCancelled()) return;
            try { result.complete(build(cx,cz,snapshot)); }
            catch (RuntimeException failure) { result.completeExceptionally(failure); }
        };
        try {
            WORK.execute(task);
            pending.put(key,new Pending(result,task));
        } catch (java.util.concurrent.RejectedExecutionException pendingLimit) {
            return previous;
        }
        return previous;
    }

    public double workMillis() { return workMillis; }
    public int backlog() { return pending.size(); }
    public int cached() { return cache.size(); }
    public long sequence() { return sequence; }
    /** 关闭地图时停止排队工作，保留已生成的区块。再次打开时立即显示缓存。 */
    public void suspend() {
        for (var work:pending.values()) {
            work.done().cancel(false);
            WORK.remove(work.task());
        }
        pending.clear();
        cycle=0;
    }

    public void clear() {
        suspend();
        cache.clear();
        sequence++;
    }

    static Chunk build(int cx,int cz,MapGrid.ChunkSnapshot source) {
        long start=System.nanoTime();
        var levels=new ArrayList<List<Cell>>(5);
        boolean[] historicBlocks=new boolean[16];
        for (int z=0;z<16;z+=4) for (int x=0;x<16;x+=4) {
            boolean untouched=source.legacy(x,z)!=null;
            for (int b=z;b<z+4 && untouched;b++) for (int a=x;a<x+4;a++)
                if (source.exact(a,b)!=null) { untouched=false; break; }
            historicBlocks[(z/4)*4+x/4]=untouched;
        }
        for (int level=0; level<=4; level++) {
            int step=1<<level;
            var cells=new ArrayList<Cell>();
            for (int z=0; z<16; z+=step) for (int x=0; x<16; x+=step) {
                if (step<4 && historicBlocks[(z/4)*4+x/4]) {
                    if ((x&3)==0 && (z&3)==0) assemble(source,cx<<4,cz<<4,x,z,4,cells);
                } else assemble(source,cx<<4,cz<<4,x,z,step,cells);
            }
            levels.add(List.copyOf(cells));
        }
        return new Chunk(List.copyOf(levels),source.revision(),Math.max(0,System.nanoTime()-start));
    }

    private static void assemble(MapGrid.ChunkSnapshot snapshot,int baseX,int baseZ,int x,int z,int step,List<Cell> cells) {
        int exact=0,sumY=0,source=0,rr=0,gg=0,bb=0,material=0;
        MapAtlas.Tile representative=null;
        MapAtlas.Tile legacy=snapshot.legacy(x,z);
        boolean sameLegacy=legacy!=null;
        for (int b=z;b<z+step;b++) for (int a=x;a<x+step;a++) {
            var tile=snapshot.exact(a,b);
            if (sameLegacy && snapshot.legacy(a,b)!=legacy) sameLegacy=false;
            if (tile==null) continue;
            if (representative==null || tile.y()>representative.y()) representative=tile;
            exact++;
            sumY+=tile.y();
            source|=tile.discovery();
            int rgb=tile.biomeColor()!=0?tile.biomeColor():tile.color();
            rr+=rgb>>16&255; gg+=rgb>>8&255; bb+=rgb&255;
            if (tile.material()>material) material=tile.material();
        }

        int px=baseX+x, pz=baseZ+z;
        if (exact==step*step) {
            int rgb=((rr/exact)<<16)|((gg/exact)<<8)|(bb/exact);
            cells.add(new Cell(px,pz,step,Math.round((float)sumY/exact),step==1?representative.material():material,
                    source,rgb,representative.biomeColor(),false,step==1?representative.exterior():List.of()));
        } else if (exact==0 && sameLegacy && step<=4) {
            cells.add(new Cell(px,pz,step,legacy.y(),legacy.material(),legacy.discovery(),0,0,true,List.of()));
        } else if (step>1 && (exact>0 || containsLegacy(snapshot,x,z,step))) {
            int half=step/2;
            for (int dz=0;dz<step;dz+=half) for (int dx=0;dx<step;dx+=half)
                assemble(snapshot,baseX,baseZ,x+dx,z+dz,half,cells);
        }
    }

    private static boolean containsLegacy(MapGrid.ChunkSnapshot source,int x,int z,int step) {
        int lastX=x+step-1,lastZ=z+step-1;
        for (int zz=z & ~3; zz<=lastZ; zz+=4) for (int xx=x & ~3; xx<=lastX; xx+=4)
            if (source.legacy(xx,zz)!=null) return true;
        return false;
    }
}
