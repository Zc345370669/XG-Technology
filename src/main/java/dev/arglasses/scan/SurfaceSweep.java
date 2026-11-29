package dev.arglasses.scan;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.upgrade.ScanTiers;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** 每次有效释放建立一次地表图。网络不参与客户端的扫描判定。 */
public final class SurfaceSweep {
    public record Aim(Vec3 from, Vec3 to, boolean valid) {}
    public final TerrainFront front;
    public final Vec3 origin;
    public final double speed;
    private double range;
    private final int fade, gridLife;
    private double travel, finished = Double.POSITIVE_INFINITY;
    private double previousRadius, currentRadius;
    private final Set<UUID> marked = new HashSet<>();

    private SurfaceSweep(ProjectionSettings config, SurfaceProbe.Seed seed, SurfaceProbe probe, int range) {
        origin=seed.point();
        speed=config.scanSpeed;
        this.range=range;
        fade=config.scanWaveFade;
        gridLife=config.scanGridLife;
        front=new TerrainFront(new TerrainFront.Point(origin.x,origin.y,origin.z),80,seed.face(),probe);
        front.range(range);
    }

    public static SurfaceSweep from(Minecraft mc, ProjectionSettings config, boolean remote) {
        var probe=new SurfaceProbe(mc.level);
        int range=range(mc);
        var from=mc.player.position().add(0,.75,0);
        var to=from.add(0,-2.25,0);
        if (remote) {
            Camera camera=mc.gameRenderer.getMainCamera();
            from=camera.getPosition();
            var direction=camera.getLookVector();
            double length=range+from.distanceTo(mc.player.getEyePosition());
            to=from.add(direction.x()*length,direction.y()*length,direction.z()*length);
        }
        var seed=probe.seed(SurfaceProbe.ray(mc.level,mc.player,from,to));
        return seed != null && withinRange(mc, seed.point(), range) ? new SurfaceSweep(config,seed,probe,range) : null;
    }

    /** 相机射线只负责选点，距离以玩家世界坐标为准。 */
    public static int range(Minecraft mc) {
        return ScanTiers.distance(Upgrades.level(mc.player, UpgradeModule.SCAN_DISTANCE));
    }

    static boolean withinRange(Minecraft mc, Vec3 point, double range) {
        return mc.player.position().distanceToSqr(point) <= range * range;
    }

    public static Aim aim(Minecraft mc, ProjectionSettings config) {
        int range=range(mc);
        Camera camera=mc.gameRenderer.getMainCamera();
        var from=camera.getPosition();
        var direction=camera.getLookVector();
        double length=range+from.distanceTo(mc.player.getEyePosition());
        var to=from.add(direction.x()*length,direction.y()*length,direction.z()*length);
        var result=SurfaceProbe.ray(mc.level,mc.player,from,to);
        var valid=new SurfaceProbe(mc.level).seed(result) != null && withinRange(mc, result.getLocation(), range);
        return new Aim(from,result.getLocation(),valid);
    }

    public double maxRange() { return range; }

    public void tick(int currentRange) {
        range=currentRange;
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
        travel++;
    }

    public double limit() {
        return front.exhausted() ? Math.min(range, front.extent()+.35) : range;
    }

    public boolean travelling() { return finished == Double.POSITIVE_INFINITY; }
    public boolean alive() { return travel < finished + Math.max(fade,gridLife); }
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
