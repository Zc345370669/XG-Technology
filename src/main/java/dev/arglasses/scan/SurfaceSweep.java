package dev.arglasses.scan;

import dev.arglasses.projection.ProjectionSettings;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** 每次有效释放建立一次地表图。由服务端批准的射线起点建立实机地表传播。 */
public final class SurfaceSweep {
    public record Aim(Vec3 from, Vec3 to, boolean valid) {}
    public final TerrainFront front;
    final DataIngress ingress=new DataIngress();
    final SurfaceProbe material;
    public int mineralDepth;
    public double elapsed(float partial){return travel+partial;}
    public final Vec3 origin;
    final java.util.List<Vec3> water;
    public final double speed;
    private double range;
    private final int fade, gridLife;
    private double travel, finished = Double.POSITIVE_INFINITY;
    private double previousRadius, currentRadius;
    private final Set<UUID> marked = new HashSet<>();

    private SurfaceSweep(ProjectionSettings config, SurfaceProbe.Seed seed, SurfaceProbe probe, int range) {
        origin=seed.point();water=probe.water;material=probe;
        speed=config.scanSpeed;
        this.range=range;
        fade=config.scanWaveFade;
        gridLife=config.scanGridLife;
        front=new TerrainFront(new TerrainFront.Point(origin.x,origin.y,origin.z),range,seed.face(),probe);
        front.range(range);
    }

    public static SurfaceSweep fromApproved(Minecraft mc, ProjectionSettings config, PulseNetwork.Reply reply) {
        var probe = new SurfaceProbe(mc.level);
        var hit = new net.minecraft.world.phys.BlockHitResult(reply.origin(), reply.face(), reply.block(), false);
        var seed = probe.seed(hit);
        if(seed==null)return null;
        var result=new SurfaceSweep(config,seed,probe,reply.radius());
        result.mineralDepth=reply.depth();
        return result;
    }

    public static int range(Minecraft mc) { return PulseNetwork.range(mc.player); }

    public static Aim aim(Minecraft mc, ProjectionSettings config) {
        int range=range(mc);
        var from=mc.player.getEyePosition();
        var to=from.add(mc.player.getViewVector(1).scale(range));
        var result=SurfaceProbe.ray(mc.level,mc.player,from,to);
        var valid=new SurfaceProbe(mc.level).seed(result) != null
                && mc.player.position().distanceToSqr(result.getLocation()) <= range * range;
        return new Aim(from,result.getLocation(),valid);
    }

    static boolean withinRange(Minecraft mc, Vec3 point, double range) {
        return mc.player.position().distanceToSqr(point) <= range * range;
    }

    private int cue;
    void feedback(double t){
        String id=cue==0?"lock":cue==1&&t>=15?"send":cue==2&&t>=24?"echo":cue==3&&t>=Math.max(43,Math.max(finished,24+endAge()/1.48))?"fade":null;
        if(id==null)return;
        cue++;
        var mc=Minecraft.getInstance();
        float gain=dev.arglasses.arsenal.ArsenalConfig.RADAR_VOLUME.get().floatValue();
        if(gain>0)mc.level.playLocalSound(origin.x,origin.y,origin.z,
            net.minecraft.sounds.SoundEvent.createVariableRangeEvent(dev.arglasses.ARGlasses.id("radar."+id)),
            net.minecraft.sounds.SoundSource.PLAYERS,gain,1,false);
    }
    /** 以触地为显示原点，并受已完成的地表图约束。服务端判定时间不由着色器决定。 */
    public double visibleRadius(float partial){
        return contactAt(elapsed(partial));
    }
    /** 表面路径和资源标记共享时钟。图未就绪时冻结波前，空中视觉不授予数据。 */
    double contactAt(double t){return Math.min(currentRadius,Math.max(0,t-24)*1.48*speed);}
    double afterglow(double t){
        return Math.max(0,t-Math.max(38,Math.max(finished+1,24+endAge()/1.48)));
    }
    public double maxRange() { return range; }

    public void tick(int currentRange) {
        range=Math.min(range,currentRange);
        
        front.range(range);
        previousRadius=Math.min(previousRadius,range);
        currentRadius=Math.min(currentRadius,range);
        if (travelling()) {
            previousRadius=currentRadius;
            double requested=Math.min(range,currentRadius+speed);
            front.advance(Math.min(range,requested+1.5),850);
            // 大半径的网格较密。仅推进到已处理的波前，避免画面越过仍未判定的目标。
            currentRadius=Math.max(currentRadius,front.covered(requested));
            if (currentRadius >= limit()-.00001) finished=travel;
        }
        ingress.sample(this);
        travel++;
    }

    public double limit() {
        return front.exhausted() ? Math.min(range, front.extent()+.35) : range;
    }

    public boolean travelling() { return finished == Double.POSITIVE_INFINITY; }
    public boolean alive() { return travel < Math.max(38,Math.max(finished+1,24+endAge()/1.48))+Math.max(15,Math.max(fade,gridLife)); }
    public double previousRadius() { return previousRadius; }
    public double currentRadius() { return currentRadius; }
    public double age(float partial) {
        if (travelling() || travel <= finished+1) return (previousRadius+(currentRadius-previousRadius)*partial)/speed;
        return endAge()+Math.max(0,travel-finished-2+partial);
    }
    public double radius(double lifetime) { return ScanTimeline.distance(lifetime,speed,limit()); }
    public double endAge() { return limit()/speed; }
    public float fade(double lifetime) { return ScanVisuals.waveFade(lifetime,endAge(),fade); }
    public int gridLife() { return gridLife; }
    public boolean detected(UUID id) { return marked.contains(id); }
    public void mark(UUID id) { marked.add(id); }
}
