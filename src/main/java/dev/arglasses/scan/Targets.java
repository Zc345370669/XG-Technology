package dev.arglasses.scan;

import dev.arglasses.projection.ProjectionSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import dev.arglasses.upgrade.ScanTiers;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One bounded, client-only observation cache. Sight, discovery and lock are separate. */
public final class Targets {
    public enum Kind {
        HOSTILE(dev.arglasses.projection.HologramPalette.DANGER), NEUTRAL(dev.arglasses.projection.HologramPalette.WARNING), FRIENDLY(0x69ffc1), PLAYER(0x83bbff), ITEM(0x62eafc), OTHER(0xb199ff),
        BLOCK(0x6ceaff), CONTAINER(0xf4d185);
        public final int color;
        Kind(int color) { this.color = color; }
    }

    public static final class Observation {
        public final Entity entity;
        public final UUID id;
        public final Kind kind;
        private Vec3 position;
        private Vec3 motion = Vec3.ZERO;
        private Vec3 acceleration = Vec3.ZERO;
        private long sampled = Long.MIN_VALUE;
        private long sampledAt;
        private long damageUntil = -1;
        private long discovered = Long.MIN_VALUE;
        private long intelStarted = Long.MIN_VALUE;
        private int intelHold;
        private boolean admitted;
        private boolean outlineAdmitted;
        private double pathLength;
        private int aimBand;
        int intelPlacement = -1;
        private double distance;
        private boolean visible;

        private Observation(Entity entity, Kind kind) {
            this.entity = entity;
            id = entity.getUUID();
            this.kind = kind;
        }

        public Vec3 motion() { return motion; }
        public Vec3 projectedOffset(double ticks) {
            Vec3 correction=acceleration.scale(dev.arglasses.ballistic.AimDynamics.accelerationTime(ticks));
            double distance=correction.length();
            return motion.scale(ticks).add(distance>.5?correction.scale(.5/distance):correction);
        }
        public boolean visible() { return visible; }
        public double distance() { return distance; }
        public float health() { return entity instanceof LivingEntity living ? living.getHealth() : 0; }
        public float maxHealth() { return entity instanceof LivingEntity living ? living.getMaxHealth() : 0; }
    }

    public record Surface(Vec3 position, Component name, Kind kind) {}

    private static final int MAX_CACHE = 128;
    private static final Map<Integer, Observation> cache = new HashMap<>();
    private static final List<Observation> bars = new ArrayList<>(8);
    private static final List<Observation> marks = new ArrayList<>(16);
    private static Observation sight, lock, aim;
    private static int intelLimit = 2;
    private static long aimAt, tick;
    private static Observation opticTarget;
    private static int opticTicks;
    private static final ScanTimeline TIMELINE = new ScanTimeline();
    private static SurfaceSweep sweep;
    private static long scanSequence, pendingSequence, pendingUntil;
    private static net.minecraft.client.multiplayer.ClientLevel requestedWorld;
    private static Surface surface;

    private Targets() {}

    public static void clear() {
        cache.clear();
        bars.clear();
        marks.clear();
        sight = lock = aim = null;
        opticTarget = null;
        opticTicks = 0;
        surface = null;
        sweep = null;
        aimAt = tick = 0;
        TIMELINE.reset();
        pendingSequence=0;
        requestedWorld=null;
    }

    public enum Start { STARTED, INVALID_SURFACE, COOLDOWN }

    public static Start start(Minecraft mc, ProjectionSettings config, boolean remote) {
        if (!TIMELINE.ready(tick,sweep!=null) || pendingSequence!=0 && tick < pendingUntil) return Start.COOLDOWN;
        if (remote && !SurfaceSweep.aim(mc, config).valid()) return Start.INVALID_SURFACE;
        if (mc.getConnection() == null) return Start.INVALID_SURFACE;
        pendingSequence=++scanSequence;
        pendingUntil=tick+25;
        requestedWorld=mc.level;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new PulseNetwork.Request(remote, pendingSequence));
        return Start.STARTED;
    }

    public static void receive(PulseNetwork.Reply reply, Minecraft mc, ProjectionSettings config) {
        if (pendingSequence != reply.sequence() || mc.level == null || mc.level != requestedWorld
                || !mc.level.dimension().location().equals(reply.dimension())) return;
        pendingSequence=0;
        requestedWorld=null;
        if (mc.player == null || mc.screen != null || !dev.arglasses.equipment.Equipment.canEquip(
                dev.arglasses.equipment.Equipment.worn(mc.player))) return;
        var next=reply.status()==PulseNetwork.Status.APPROVED ? SurfaceSweep.fromApproved(mc,config,reply) : null;
        if (next == null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(reply.status()==PulseNetwork.Status.COOLDOWN
                    ? "scan.arglasses.cooldown" : "scan.arglasses.invalid_surface"), true);
            return;
        }
        sweep=next;
        TIMELINE.started(tick,config.scanCooldown);
    }

    public static SurfaceSweep sweep() { return sweep; }
    public static double age(Observation target, float partial) { return scanned(target) ? tick-target.discovered+partial : Double.POSITIVE_INFINITY; }

    public static void toggleLock() {
        lock = lock == null && sight != null && assistable(sight.entity) ? sight : null;
    }

    public static Observation lockedTarget() { return lock != null && lock.visible ? lock : null; }
    public static boolean locked(Observation o) { return lock != null && lock == o && o.visible; }
    public static boolean scanned(Observation o) { return o.discovered != Long.MIN_VALUE; }
    public static float panel(Observation o, ProjectionSettings config, float partial) {
        return locked(o) ? 1 : ScanVisuals.panel(age(o,partial),config.scanHold,config.scanPanelFade);
    }
    /** 只允许准星真实命中的已扫描目标获得瞄具强调。取消 ADS 后显示方即时停止强调。 */
    public static Observation opticTarget(float partial, int lifetime) {
        return opticTicks >= 3 && opticTarget != null && age(opticTarget,partial)<lifetime
                && marks.contains(opticTarget) ? opticTarget : null;
    }

    static double markLifetime(int outline, int hold, int fade, int close) {
        return Math.max(outline, hold + fade + close);
    }
    public static List<Observation> marks() { return marks; }
    /** 先保留上一刻已入选的目标，只有锁定或真实准星命中能打断既有排序。 */
    public static boolean focused(Observation o) { return o == sight || o == lock; }
    public static int intelLimit() { return intelLimit; }
    static double intelAge(Observation o, float partial) {
        return o.intelStarted == Long.MIN_VALUE ? 0 : tick - o.intelStarted + partial;
    }

    /** 只有确实排到屏幕位置的卡片才开始动画；离屏后继续原计时。 */
    static void intelShown(Observation o) {
        if (scanned(o) && o.intelStarted == Long.MIN_VALUE) o.intelStarted = tick;
    }
    static int intelHold(Observation o) { return Math.max(o.intelHold, focused(o) ? 100 : 0); }

    public static List<Observation> bars() { return bars; }
    public static Surface surface(Minecraft mc, boolean passive, int range) {
        return passive && surface != null && surface.position().distanceToSqr(mc.player.getEyePosition()) <= range*range ? surface:null;
    }

    public static Observation primary(boolean passive, boolean active, int passiveRange) {
        if (lock != null && lock.visible) return lock;
        if (passive && sight != null && sight.distance <= passiveRange) return sight;
        if (active) for (var o : marks) if (o.visible) return o;
        return null;
    }

    /** Shared, bounded scan telemetry for optional weapon/vehicle lead prediction.
     * Returns no data for stale, hidden or replaced entities; callers must fall back
     * to their own live observations rather than treating missing telemetry as zero motion.
     */
    public static java.util.Optional<dev.arglasses.ballistic.RealtimeIntercept.Motion> ballisticMotion(Entity entity) {
        if (entity == null || entity.isRemoved() || !entity.isAlive()) return java.util.Optional.empty();
        Observation observation = cache.get(entity.getId());
        long worldTime = entity.level().getGameTime();
        if (observation == null || observation.entity != entity || !observation.id.equals(entity.getUUID())
                || !observation.visible || observation.position == null || observation.sampled == Long.MIN_VALUE
                || tick < observation.sampled || tick - observation.sampled > 2
                || worldTime < observation.sampledAt || worldTime - observation.sampledAt > 2)
            return java.util.Optional.empty();
        Vec3 center = entity.getBoundingBox().getCenter();
        if (!dev.arglasses.ballistic.Ballistics.finite(center)
                || !dev.arglasses.ballistic.Ballistics.finite(observation.motion)
                || !dev.arglasses.ballistic.Ballistics.finite(observation.acceleration))
            return java.util.Optional.empty();
        Vec3 acceleration = observation.acceleration;
        if (acceleration.lengthSqr() > .09) acceleration = acceleration.normalize().scale(.3);
        return java.util.Optional.of(new dev.arglasses.ballistic.RealtimeIntercept.Motion(
                center, observation.motion, acceleration, 3));
    }

    public static Observation aim() {
        if (lock != null && lock.visible && lock.entity instanceof LivingEntity) return lock;
        return aim != null && aim.visible && aim.entity instanceof LivingEntity ? aim : null;
    }

    public static Observation damage(Minecraft mc, int id) {
        Entity entity = mc.level.getEntity(id);
        if (!valid(mc, entity) || !visible(mc, entity)) return null;
        var observation = observe(mc, entity, true);
        observation.damageUntil = tick + 24;
        return observation;
    }

    public static Entity observedEntity(Minecraft mc, int id, UUID uuid) {
        Entity e = mc.level.getEntity(id);
        var observation = cache.get(id);
        return valid(mc, e) && uuid.equals(e.getUUID()) && observation != null && observation.visible ? e : null;
    }

    public static void tick(Minecraft mc, ProjectionSettings config, boolean scanAllowed, boolean trackingAllowed, boolean drawBars) {
        tick++;
        if (!scanAllowed) { sweep = null; marks.clear(); }
        if (!trackingAllowed) lock = null;
        var viewer = mc.player;
        var start = viewer.getEyePosition();
        int range = SurfaceSweep.range(mc);
        var direction = viewer.getLookAngle().scale(Math.max(48, range));
        var block = mc.level.clip(new ClipContext(start, start.add(direction), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, viewer));
        Entity direct = mc.hitResult instanceof EntityHitResult hit && valid(mc, hit.getEntity()) ? hit.getEntity() : null;
        if (direct == null) {
            var hit = ProjectileUtil.getEntityHitResult(mc.level, viewer, start, block.getLocation(),
                    new AABB(start, block.getLocation()).inflate(.35), e -> valid(mc, e) && (e.isPickable() || e instanceof ItemEntity),
                    .14f);
            direct = hit == null ? null : hit.getEntity();
        }
        Kind directKind = direct == null ? null : kind(direct);
        boolean displaySight = directKind != null && config.scanKinds.contains(directKind);
        boolean trackAim = direct instanceof LivingEntity && assistable(direct);
        var directObservation = displaySight || trackAim ? observe(mc, direct, true, directKind) : null;
        sight = displaySight ? directObservation : null;
        if (trackAim) {
            aim = directObservation;
            aimAt = tick;
        } else if (aim != null) {
            if (tick - aimAt > 5 || !valid(mc, aim.entity) || aim.entity.getEyePosition()
                    .subtract(start).normalize().dot(viewer.getLookAngle()) < .975 || !visible(mc, aim.entity)) aim = null;
            else observe(mc, aim.entity, true);
        }
        surface = sight == null && block.getType() == HitResult.Type.BLOCK ? surface(mc, block, config) : null;
        if (lock != null) {
            if (!valid(mc, lock.entity) || !assistable(lock.entity) || lock.entity.distanceToSqr(viewer) > Math.max(48,range) * Math.max(48,range) || !config.scanKinds.contains(lock.kind)) lock = null;
            else observe(mc, lock.entity, visible(mc, lock.entity));
        }
        cache.values().removeIf(o -> !valid(mc, o.entity) || tick - o.sampled > Math.max(30, config.scanHold));
        if (tick % 3 == 0) {
            int checked = 0;
            for (var o : cache.values()) {
                if (o.damageUntil >= tick && checked++ < 24) observe(mc, o.entity, visible(mc, o.entity));
            }
        }
        if (sweep != null) {
            boolean travelling=sweep.travelling();
            sweep.tick(range);
            if (travelling) scan(mc,config);
            if (!sweep.alive()) sweep=null;
        }
        if (drawBars && tick % Math.max(3, config.interval()) == 1) refreshBars(mc);
        if (!drawBars) bars.clear();
        intelLimit = ScanTiers.capacity(Upgrades.level(viewer, UpgradeModule.SCAN_CAPACITY));
        double life = markLifetime(config.scanOutlineLife, config.scanIntelOpen + 100, config.scanIntelContentFade, config.scanPanelFade);
        marks.removeIf(o -> (age(o,0) >= life && (o.intelStarted == Long.MIN_VALUE || intelAge(o,0) >= life))
                || !valid(mc, o.entity) || (o.entity.distanceToSqr(viewer) > range * range || o.pathLength > range)
                || !config.scanKinds.contains(o.kind));
        var nextOptic = sight != null && sight.visible && marks.contains(sight) ? sight : null;
        if (nextOptic != opticTarget || nextOptic == null) opticTicks = 0;
        opticTarget = nextOptic;
        if (nextOptic != null && opticTicks < 3) opticTicks++;
        for (var o : marks) if (o.sampled != tick) {
            // 穿墙轮廓不依赖每帧射线，卡片可见性分三批更新。
            boolean seen = (o.entity.getId()+tick)%3 == 0 ? visible(mc,o.entity) : o.visible;
            observe(mc,o.entity,seen);
        }
        selectIntel(config,viewer.getEyePosition(),viewer.getLookAngle());
    }

    private static void scan(Minecraft mc, ProjectionSettings config) {
        double current=sweep.currentRadius(), previous=sweep.previousRadius();
        if (current <= 0 || current <= previous) return;
        var candidates=mc.level.getEntities(mc.player,AABB.ofSize(sweep.origin,2*current+1,2*current+1,2*current+1),
                entity -> valid(mc,entity) && config.scanKinds.contains(kind(entity)) && !sweep.detected(entity.getUUID()));
        candidates.sort(Comparator.comparingDouble(entity -> entity.position().distanceToSqr(sweep.origin)));
        int checked=0;
        for(var entity:candidates) {
            var feet=entity.position();
            double arrival=sweep.front.arrival(feet.x,feet.y,feet.z);
            if(!ScanTimeline.crossed(arrival,previous,current,.2)
                    || !SurfaceSweep.withinRange(mc,feet,sweep.maxRange())) continue;
            if(checked++ >= 32) break;
            boolean seen=visible(mc,entity);
            sweep.mark(entity.getUUID());
            var observation=observe(mc,entity,seen);
            if(!marks.contains(observation) && marks.size()>=48) {
                var worst=marks.getLast();
                if (!focused(observation) && (worst.admitted || focused(worst) || worst.distance <= observation.distance)) continue;
                marks.removeLast();
            }
            observation.discovered=tick;
            observation.pathLength=arrival;
            observation.intelStarted=Long.MIN_VALUE;
            observation.intelHold=100;
            observation.intelPlacement=-1;
            if(!marks.contains(observation)) marks.add(observation);
        }
    }

    private static void selectIntel(ProjectionSettings config, Vec3 eye, Vec3 look) {
        for (var o : marks) {
            var to = o.entity.getEyePosition();
            double x=to.x-eye.x, y=to.y-eye.y, z=to.z-eye.z;
            double cos = (x*look.x+y*look.y+z*look.z) / Math.max(.01,Math.sqrt(x*x+y*y+z*z));
            // 既有目标的退出角略宽，避免准星在临界点附近反复换卡。
            o.aimBand = cos >= (o.admitted ? .985 : .992) ? 0 : 1;
        }
        marks.sort(INTEL_PRIORITY);

        int admitted = 0;
        for (var o : marks) {
            boolean active = o.intelStarted == Long.MIN_VALUE
                    || intelAge(o,0) < config.scanIntelOpen + intelHold(o) + config.scanIntelContentFade + config.scanPanelFade;
            boolean activeOutline = age(o,0) < config.scanOutlineLife && o.entity instanceof LivingEntity;
            boolean activeIntel = active && o.visible && o.entity instanceof LivingEntity;
            boolean selected = (activeOutline || activeIntel) && admitted < intelLimit;
            if (selected) admitted++;
            o.outlineAdmitted = selected && activeOutline;
            o.admitted = selected && activeIntel;
            if (o.admitted && focused(o)) o.intelHold=100;
        }
    }

    private static final Comparator<Observation> INTEL_PRIORITY = Comparator
            .comparingInt((Observation o) -> focused(o) ? -1 : o.aimBand)
            .thenComparing(o -> !o.admitted && !o.outlineAdmitted).thenComparingDouble(o -> o.distance)
            .thenComparingInt(o -> o.entity.getId());

    static boolean outlineSelected(Observation o) { return o.outlineAdmitted; }

    /** 使用实际成功布置的卡片计数。卡片展开完成以后，保持已承诺的停留时间。 */
    static void intelPopulation(Observation o,int count,int open) {
        if (scanned(o) && o.intelStarted!=Long.MIN_VALUE && intelAge(o,0)<open)
            o.intelHold=ScanTiers.hold(count,focused(o));
    }

    public static boolean intelSelected(Observation o) { return !scanned(o) || o.admitted; }

    private static void refreshBars(Minecraft mc) {
        bars.clear();
        var mobs = mc.level.getEntitiesOfClass(Mob.class, mc.player.getBoundingBox().inflate(18),
                e -> valid(mc, e) && e.distanceToSqr(mc.player) <= 324);
        mobs.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
        int checked = 0;
        for (Mob mob : mobs) {
            if (checked++ >= 28 || bars.size() == 8) break;
            if (visible(mc, mob)) bars.add(observe(mc, mob, true));
        }
    }

    private static Observation observe(Minecraft mc, Entity entity, boolean seen) {
        return observe(mc, entity, seen, null);
    }

    private static Observation observe(Minecraft mc, Entity entity, boolean seen, Kind knownKind) {
        var entry = cache.get(entity.getId());
        if (entry == null || entry.entity != entity) {
            entry = new Observation(entity, knownKind == null ? kind(entity) : knownKind);
            if (cache.size() < MAX_CACHE) cache.put(entity.getId(), entry);
        }
        if (entry.sampled != tick) {
            Vec3 position = entity.position();
            Vec3 delta = entry.position == null ? position.subtract(new Vec3(entity.xo, entity.yo, entity.zo))
                    : position.subtract(entry.position).scale(1d / Math.max(1, tick - entry.sampled));
            if (!seen || delta.lengthSqr()>144 || entry.position==null || tick-entry.sampled>3) {
                entry.motion=seen && delta.lengthSqr()<=144?delta:Vec3.ZERO;
                entry.acceleration=Vec3.ZERO;
            } else {
                Vec3 variation=delta.subtract(entry.motion);
                boolean turning=entry.motion.lengthSqr()>.014 && delta.lengthSqr()>.014
                        && entry.motion.normalize().dot(delta.normalize())<.60;
                entry.motion=turning?delta:entry.motion.lerp(delta,.69);
                entry.acceleration=turning || variation.lengthSqr()>.49?Vec3.ZERO:entry.acceleration.lerp(variation,.45);
            }
            entry.position = position;
            entry.sampled = tick;
            entry.sampledAt = entity.level().getGameTime();
        }
        entry.distance = mc.player.distanceTo(entity);
        entry.visible = seen;
        return entry;
    }

    private static Surface surface(Minecraft mc, BlockHitResult block, ProjectionSettings config) {
        var state = mc.level.getBlockState(block.getBlockPos());
        var kind = state.hasBlockEntity() ? Kind.CONTAINER : Kind.BLOCK;
        if (!config.scanKinds.contains(kind)) return null;
        return new Surface(block.getLocation().add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(.025)),
                state.getBlock().getName(), kind);
    }

    public static boolean valid(Minecraft mc, Entity e) {
        return mc.player != null && e != null && !e.isRemoved() && e != mc.player
                && e != mc.player.getVehicle() && e.level() == mc.level && e.isAlive()
                && !e.isSpectator() && !e.isInvisibleTo(mc.player);
    }

    public static boolean visible(Minecraft mc, Entity e) {
        return valid(mc, e) && (visiblePoint(mc, center(e)) || visiblePoint(mc, e.getEyePosition()));
    }

    private static boolean visiblePoint(Minecraft mc, Vec3 position) {
        return mc.level.clip(new ClipContext(mc.player.getEyePosition(), position,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    private static Vec3 center(Entity e) {
        return e.position().add(0, e.getBbHeight() * .5, 0);
    }

    private static boolean assistable(Entity entity) {
        var player = Minecraft.getInstance().player;
        return player == null || !dev.arglasses.compat.entity.EntityRelations.friendly(entity,player,player.getUUID());
    }

    private static Kind kind(Entity e) {
        var viewer = Minecraft.getInstance().player;
        var relation = dev.arglasses.compat.entity.EntityRelations.of(e,viewer,viewer == null ? null : viewer.getUUID());
        if (relation == dev.arglasses.compat.entity.EntityRelations.Relation.FRIEND) return Kind.FRIENDLY;
        if (relation == dev.arglasses.compat.entity.EntityRelations.Relation.NEUTRAL) return Kind.NEUTRAL;
        if (e instanceof Player) return Kind.PLAYER;
        if (e instanceof ItemEntity) return Kind.ITEM;
        if (e instanceof NeutralMob neutral && !neutral.isAngry()) return Kind.NEUTRAL;
        if (e instanceof Enemy) return Kind.HOSTILE;
        if (e instanceof Mob) return Kind.FRIENDLY;
        return Kind.OTHER;
    }
}
