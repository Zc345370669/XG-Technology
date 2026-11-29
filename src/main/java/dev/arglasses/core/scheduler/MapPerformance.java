package dev.arglasses.core.scheduler;

import com.mojang.logging.LogUtils;
import dev.arglasses.core.config.FusionConfig;
import java.util.Arrays;

/** 客户端地图与附加摄像头共享预算。测量渲染提交 CPU 时间，保持 Minecraft 帧率选项原样。 */
public final class MapPerformance {
    private static final boolean PROFILE=Boolean.getBoolean("arglasses.map.profile");
    private static final MapLoadController CONTROL = new MapLoadController();
    private static final double[] FRAMES = new double[180];
    private static int write, count, queued, faces, uploads, sampledCells;
    private static long previous, evaluation, nextLog, lastCamera, lastMap;
    private static double frame=16.7, map, camera, mesh, variance, identification, markerDraw;

    private MapPerformance() {}

    public static void frame(long now,boolean world,boolean open) {
        long span=now-previous;
        previous=now;
        if (!world) {
            CONTROL.reset();
            count=write=queued=faces=uploads=sampledCells=0;
            frame=16.7; map=camera=mesh=variance=identification=markerDraw=0;
            evaluation=nextLog=lastCamera=lastMap=0;
            return;
        }
        if (span<1_000_000L || span>500_000_000L) return;
        double ms=span/1e6;
        variance+=(Math.abs(ms-frame)-variance)*.06;
        frame+=(ms-frame)*.06;
        FRAMES[write++]=ms;
        write%=FRAMES.length;
        count=Math.min(FRAMES.length,count+1);
        if (now-lastCamera>300_000_000L) camera*=.97;
        identification*=.98; markerDraw*=.98;
        if (!open && now-lastMap>300_000_000L) { map*=.90; queued=faces=uploads=0; }
        if (!FusionConfig.MAP_AUTO.get()) CONTROL.reset();
        else if (now>=evaluation || now<evaluation-1_000_000_000L) {
            evaluation=now+230_000_000L;
            double target=1000d/FusionConfig.MAP_TARGET_FPS.get();
            CONTROL.update(frame, target, map+camera*.7+identification*.25+markerDraw*.4+Math.min(4,mesh)*.18,queued);
        }
        if (PROFILE && count>=35 && (now>=nextLog || now<nextLog-3_000_000_000L)) {
            nextLog=now+2_000_000_000L;
            var ordered=Arrays.copyOf(FRAMES,count);
            Arrays.sort(ordered);
            double sum=0;
            for (var t:ordered) sum+=t;
            int firstSlow=Math.max(0,count-(int)Math.ceil(count*.01));
            double slow=0;
            for (int i=firstSlow;i<count;i++) slow+=ordered[i];
            var runtime=Runtime.getRuntime();
            LogUtils.getLogger().info("MAP_QA,open={},quality={},stage={},frames={},fps={},low1={},frameMs={},jitterMs={},mapCpuMs={},meshCpuMs={},cameraCpuMs={},backlog={},quads={},uploads={},observed={},heapMiB={},identificationCpuMs={},identificationDrawMs={}",
                    open,FusionConfig.MAP_QUALITY.get(),stage(),count,round(count*1000d/sum),round((count-firstSlow)*1000d/slow),
                    round(frame),round(variance),round(map),round(mesh),round(camera),queued,faces,uploads,sampledCells,
                    (runtime.totalMemory()-runtime.freeMemory())/(1024*1024),round(identification),round(markerDraw));
        }
    }

    public static void map(long start,long end,int quads,int batches,int observed,double meshMs,int queue) {
        double measured=sample(start,end);
        map+=(measured-map)*.14;
        mesh=meshMs;
        queued=queue;
        faces=quads;
        uploads=batches;
        sampledCells=observed;
        lastMap=end;
    }

    public static void camera(long start,long end) {
        camera+=(sample(start,end)-camera)*.12;
        lastCamera=end;
    }

    public static void identification(long start,long end,boolean drawing) {
        double milliseconds=sample(start,end);
        if(drawing) markerDraw+=(milliseconds-markerDraw)*.18;
        else identification+=(milliseconds-identification)*.18;
    }

    private static double sample(long start,long end) { return Math.clamp((end-start)/1e6,0,150); }
    private static double round(double value) { return Math.round(value*100d)/100d; }
    public static int stage() { return CONTROL.stage(); }

    public static double cameraResolution(boolean mapOpen) {
        var priority=FusionConfig.MAP_CAMERA_PRIORITY.get();
        double window=mapOpen ? switch(priority) { case MAP -> .44; case BALANCED -> .60; case CAMERA -> .82; } : 1;
        return window * (stage()>=8 ? .62 : stage()>=7 ? .82 : 1);
    }

    public static int cameraFps(int nativeFps,boolean mapOpen) {
        var priority=FusionConfig.MAP_CAMERA_PRIORITY.get();
        if (mapOpen) nativeFps=Math.min(nativeFps,switch(priority) {case MAP -> 8; case BALANCED -> 13; case CAMERA -> 22;});
        return Math.max(5, (int)(nativeFps*(stage()>=8 ? .55 : stage()>=7 ? .75 : 1)));
    }
}
