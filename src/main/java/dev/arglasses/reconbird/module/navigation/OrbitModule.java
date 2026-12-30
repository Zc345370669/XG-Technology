package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.core.config.ReconFlightConfig;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** 服务端盘旋意图。以机体真实方位计算前视点，复用原有速度控制和载入区块碰撞检查。 */
public final class OrbitModule implements BirdModule {
    public enum Mode { OFF, PLAYER, FIXED }
    private static final double[] RADII = {1,.70,.45,.28};
    private static final double[] LIFTS = {-2,3};
    private int clearanceBand, openChecks;
    private Vec3 lastProgress;
    private int idleChecks;
    private Mode mode = Mode.OFF;
    private Vec3 center;
    private String dimension;
    private int retry;
    private int misses;
    private boolean hold, personal, smart, trackingOwner;
    private Vec3 ownerSample;
    private Vec3 travel = Vec3.ZERO;

    @Override public String id() { return "orbit"; }
    public Mode mode() { return mode; }
    public boolean holding() { return hold; }
    public boolean personal() { return personal; }
    public boolean trackingOwner() { return smart && trackingOwner; }

    public void startSmart(ReconBirdEntity bird, Vec3 location) {
        start(bird, Mode.PLAYER, location);
        personal = smart = true;
    }

    public void startAutonomousPatrol(ReconBirdEntity bird, Vec3 location) {
        start(bird, Mode.FIXED, location);
        personal = true;
    }

    public void start(ReconBirdEntity bird, Mode next, Vec3 location) {
        mode = next;
        personal = smart = trackingOwner = false;
        travel = Vec3.ZERO;
        ownerSample = null;
        center = location;
        dimension = bird.level().dimension().location().toString();
        retry = misses = clearanceBand = openChecks = idleChecks = 0;
        lastProgress=null;
        hold = false;
    }

    /** 任务切换时只清理由盘旋占用的导航槽。 */
    public void stop(ReconBirdEntity bird) {
        if (mode == Mode.OFF) return;
        mode = Mode.OFF;
        personal = smart = trackingOwner = false;
        center = null;
        hold = false;
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
    }

    @Override public void serverTick(ReconBirdEntity bird) {
        if (mode == Mode.OFF) return;
        var owner = BirdCommandService.loadedOwner(bird);
        var nav = bird.getBirdModules().require("navigation", NavigationModule.class);
        var flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (!bird.level().dimension().location().toString().equals(dimension)) {
            stop(bird);
            return;
        }
        if (retry-- > 0) return;
        retry = 9;
        if (!BirdCommandService.authorized(owner, bird)) {
            nav.clearTarget();
            hold = true;
            retry = 19;
            return;
        }
        // 飞行模块处理过渡；保留离手抛物线阶段，避免重新写入速度。
        if (flight.state() == FlightState.TAKING_OFF && flight.ticksInState() < 8) return;
        var settings = bird.getBirdModules().require("autonomy", AutonomyModule.class).settings();
        if (smart) {
            Vec3 origin = owner.position();
            Vec3 displacement = ownerSample == null ? Vec3.ZERO : origin.subtract(ownerSample).multiply(1, 0, 1);
            ownerSample = origin;
            if (displacement.lengthSqr() > 256) displacement = Vec3.ZERO;
            travel = travel.lerp(displacement, .55);
            trackingOwner = travel.horizontalDistanceSqr() > (trackingOwner ? .36 : 1.0);
        }
        if (mode==Mode.PLAYER && (smart || ReconFlightConfig.TRACK_OWNER.get())) {
            Vec3 origin=owner.position();
            // 主人快速移动时重置盘旋中心，机体仍由碰撞及速度控制逐步跟进。
            center=center==null || center.distanceToSqr(origin)>256?origin:center.lerp(origin,.35);
        }
        Vec3 radial = bird.position().subtract(center);
        double angle = radial.horizontalDistanceSqr() < .25 ? Math.toRadians(bird.getYRot()) : Math.atan2(radial.z, radial.x);
        double height = center.y + (personal ? settings.height() : ReconFlightConfig.HEIGHT.get());
        double radius = personal ? settings.radius() : ReconFlightConfig.RADIUS.get();
        double advance = ReconFlightConfig.CLOCKWISE.get() ? .48 : -.48;
        Vec3 position=bird.position();
        if (lastProgress!=null && lastProgress.distanceToSqr(position)<.26) idleChecks++;
        else idleChecks=0;
        lastProgress=position;

        if (nav.isStalled() || idleChecks>=4) {
            nav.clearTarget();
            idleChecks=0;
            if (ReconFlightConfig.ADAPT_RADIUS.get()) clearanceBand=Math.min(clearanceBand+1,RADII.length-1);
        }
        Vec3 goal=null;
        if (trackingOwner()) {
            Vec3 trailing = center.subtract(travel.normalize().scale(settings.distance())).add(0, settings.height(), 0);
            goal = clearGoal(bird, trailing, ReconFlightConfig.ADAPT_TERRAIN.get());
        }
        if (goal == null && bird.getY()<height-2.5 && clearanceBand==0)
            goal=clearGoal(bird,new Vec3(bird.getX(),Math.min(height,bird.getY()+6),bird.getZ()),false);
        int bands=ReconFlightConfig.ADAPT_RADIUS.get()?RADII.length:1;
        int found=Math.min(clearanceBand,bands-1);
        for (;goal==null && found<bands;found++) {
            double range=radius*RADII[found];
            double turn=advance*(found>1?.67:1);
            Vec3 candidate=around(center,angle+turn,range,height);
            goal=clearGoal(bird,candidate,ReconFlightConfig.ADAPT_TERRAIN.get());
            if (goal==null && found>0 && ReconFlightConfig.ADAPT_TERRAIN.get()) {
                for (double lift:LIFTS) {
                    double localHeight=Math.max(center.y+3,Math.min(height+lift,bird.getY()+4));
                    candidate=around(center,angle+turn,range,localHeight);
                    goal=clearGoal(bird,candidate,false);
                    if (goal!=null) break;
                }
            }
            if (goal!=null) break;
        }
        if (goal!=null && flight.flyTo(bird,goal)) {
            nav.markTransientTarget();
            if (found!=clearanceBand) openChecks=0;
            clearanceBand=found;
            if (clearanceBand>0 && ++openChecks>=9) { clearanceBand--; openChecks=0; }
            misses=0;
            hold=false;
            return;
        }
        if (++misses>=2) {
            nav.clearTarget();
            if (flight.state()==FlightState.TAKING_OFF && bird.onGround()) flight.requestState(FlightState.LANDING);
            else if (flight.state()==FlightState.FLYING || flight.state()==FlightState.GLIDING)
                flight.requestState(FlightState.HOVERING);
            hold=true;
            retry=29;
        }
    }

    public double speedFactor() {
        if (trackingOwner() && clearanceBand == 0) return Math.min(1.12, .85 + .08 * travel.horizontalDistance());
        return .58 + .42 * RADII[clearanceBand];
    }

    private static Vec3 around(Vec3 center,double angle,double range,double height) {
        return new Vec3(center.x+Math.cos(angle)*range,height,center.z+Math.sin(angle)*range);
    }

    private static Vec3 clearGoal(ReconBirdEntity bird, Vec3 candidate, boolean terrain) {
        var level = bird.level();
        BlockPos column = BlockPos.containing(candidate);
        if (!NavigationModule.isFlightChunkAvailable(bird, column)) return null;
        double y = candidate.y;
        if (terrain) y = Math.max(y, level.getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ()) + 5);
        if (y <= level.getMinBuildHeight() + 1 || y >= level.getMaxBuildHeight() - 2
                || !level.getWorldBorder().isWithinBounds(column)) return null;
        Vec3 goal = new Vec3(candidate.x, y, candidate.z);
        Vec3 delta = goal.subtract(bird.position());
        Vec3 probe = bird.position().add(delta.lengthSqr() > 144 ? delta.normalize().scale(12) : delta);
        var corridor = PatrolDetourPlanner.corridor(bird, bird.position(), probe);
        return corridor == PatrolDetourPlanner.Status.CLEAR ? goal : null;
    }

    @Override public void save(CompoundTag tag) {
        if (mode == Mode.OFF || center == null) return;
        tag.putString("Mode", mode.name());
        tag.putBoolean("Smart", smart);
        tag.putBoolean("Personal", personal);
        tag.putString("Dimension", dimension);
        tag.putDouble("X", center.x);
        tag.putDouble("Y", center.y);
        tag.putDouble("Z", center.z);
    }

    @Override public void load(CompoundTag tag) {
        mode = Mode.OFF;
        if (!tag.contains("Dimension", 8) || !tag.contains("X", 99) || !tag.contains("Y", 99) || !tag.contains("Z", 99)) return;
        Vec3 location = new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
        if (!Double.isFinite(location.lengthSqr()) || Math.abs(location.x) > 30_000_000
                || Math.abs(location.z) > 30_000_000 || Math.abs(location.y) > 4096) return;
        try {
            mode = Mode.valueOf(tag.getString("Mode"));
            smart = mode == Mode.PLAYER && tag.getBoolean("Smart");
            personal = smart || tag.getBoolean("Personal");
            center = location;
            dimension = tag.getString("Dimension");
        } catch (IllegalArgumentException ignored) {
            // 未识别的未来模式保持安全待命，且仍由原 UUID 表示该实体。
        }
    }
}
