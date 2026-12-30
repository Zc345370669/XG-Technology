package dev.arglasses.ballistic;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.compat.firearm.TaczProjectileSamples;
import dev.arglasses.physics.BallisticPredictor;
import dev.arglasses.physics.BallisticPredictor.Source;
import dev.arglasses.physics.PhysicsEnvironmentAdapter;
import net.minecraft.resources.ResourceLocation;
import dev.arglasses.ui.ClientEvents;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Vanilla Minecraft simulation used only for local visual guides. */
public final class VanillaTrajectory {
    private static final MultiBufferSource.BufferSource BUFFER = MultiBufferSource.immediate(new ByteBufferBuilder(4096));
    private static final double SPREAD = 0.0172275;
    private static final Ballistics.WeaponAdapter ARROW_WEAPONS = VanillaTrajectory::parameters;
    private static Cache cache;
    private static long launchCheckTick=Long.MIN_VALUE;
    private static int retraces;
    private record Weapon(ItemStack item, Ballistics.Flight flight, Vec3 origin, Vec3 direction, boolean artillery,
                          double spread, Vec3 inherited, Source source) {}
    private record Cache(net.minecraft.world.level.Level world, long tick, Weapon weapon, Entity entity, int level,
                         List<Vec3> points, boolean blocked, double endTicks, FlightCue.Sample cue, GameIntercept.Arcs arcs, Vec3 targetPoint, String endpoint, boolean confirmed, Vec3 lead) {}

    private VanillaTrajectory() {}

    public static void clear() {
        cache = null;
        launchCheckTick=Long.MIN_VALUE;
        retraces=0;
        AimOverlay.clear();
    }

    private static boolean arrow(ItemStack stack) {
        return stack.is(Items.ARROW) || stack.is(Items.TIPPED_ARROW) || stack.is(Items.SPECTRAL_ARROW);
    }

    private static Optional<Ballistics.Parameters> parameters(ItemStack weapon, int drawTicks) {
        double speed;
        if (weapon.is(Items.BOW) && drawTicks > 0) {
            float power = BowItem.getPowerForTime(drawTicks);
            if (power < 0.1f) return Optional.empty();
            speed = power * 3.0f;
        } else if (weapon.is(Items.CROSSBOW)) {
            var ammo = weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).getItems();
            if (ammo.size() != 1 || !arrow(ammo.getFirst())) return Optional.empty();
            speed = 3.15f;
        } else if (weapon.is(Items.TRIDENT) && drawTicks >= 10
                && weapon.getOrDefault(DataComponents.ENCHANTMENTS,
                        net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).isEmpty()) {
            // 无附魔原版三叉戟。Riptide/附魔物品不复用这个近似。
            speed=2.5;
        } else if (weapon.is(Items.SNOWBALL) || weapon.is(Items.EGG) || weapon.is(Items.ENDER_PEARL)) {
            return Optional.of(new Ballistics.Parameters(1.5, .03, .99f));
        } else if (weapon.is(Items.SPLASH_POTION) || weapon.is(Items.LINGERING_POTION)) {
            return Optional.of(new Ballistics.Parameters(.5, .05, .99f));
        } else if (weapon.is(Items.EXPERIENCE_BOTTLE)) {
            return Optional.of(new Ballistics.Parameters(.7, .07, .99f));
        } else {
            return Optional.empty();
        }
        return Optional.of(new Ballistics.Parameters(speed, 0.05, 0.99f));
    }

    public static void draw(RenderLevelStageEvent event, dev.arglasses.scan.Targets.Observation target, Transform trajectory, Transform elevation,
                            boolean drawTrajectory, boolean drawLead, boolean drawArtillery) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        int level = Upgrades.levels(Equipment.worn(player)).level(UpgradeModule.BALLISTIC_PREDICTION);
        if (!drawTrajectory && !drawLead && !drawArtillery) {
            invalidate(event);
            return;
        }
        Weapon active = readWeapon(mc, drawArtillery);
        if (active==null) { clear(); return; }
        if (cache != null && cache.world != mc.level) clear();
        if (cache != null && !sameWeapon(cache.weapon,active)) {
            cache=null;
            AimOverlay.clear();
        }
        long time = mc.level.getGameTime();
        var settings = ClientEvents.projection();
        // Lv.0 已提供可验证的轨迹和提前量。等级只增加轨迹密度与散布显示。
        boolean tracking = active.artillery || drawLead || drawArtillery;
        var selected = tracking && target != null && target.visible()
                && dev.arglasses.scan.Targets.valid(mc, target.entity) ? target : null;
        Entity selectedEntity = selected == null ? null : selected.entity;
        if(time!=launchCheckTick){launchCheckTick=time;retraces=0;}
        boolean probe=cache==null || time!=cache.tick || cache.entity!=selectedEntity || cache.level!=level;
        if (!probe && changedLaunch(cache.weapon,active)) {
            if(retraces>=2){ AimOverlay.invalidate(event); return; }
            probe=true;
        }
        if (probe) {
            retraces++;
            int steps = active.artillery ? active.flight.maxTicks() : Math.min(settings.trajectoryTicks, active.flight.maxTicks());
            cache = trace(mc, active, selected, level, steps, tracking && drawLead);
        }
        var points = cache.points;
        if (active.artillery) {
            Vec3 landing = cache.blocked && !points.isEmpty() ? points.getLast() : null;
            AimOverlay.update(event, cache.entity == null ? -1 : cache.entity.getId(), landing, cache.targetPoint, 0, true,
                    FlightCue.elevation(cache.weapon.direction), cache.arcs, 0, false, null);
        } else if (tracking && (cache.cue != null || cache.blocked && !points.isEmpty())) {
            Vec3 impact = active.source != Source.TACZ_SAMPLE && cache.blocked && !points.isEmpty() ? points.getLast() : null;
            // 经过目标所在平面的样本只用于读数，不能把该位置称为碰撞着点。
            double flightTicks = impact != null ? cache.endTicks : cache.cue == null ? 0 : cache.cue.ticks();
            AimOverlay.update(event, cache.entity == null ? -1 : cache.entity.getId(), impact, cache.targetPoint,
                    flightTicks, false, 0, null, AimDynamics.gravityDrop(flightTicks,
                            active.flight.physics().gravity(),active.flight.physics().drag()), cache.confirmed,
                    cache.lead);
        } else {
            AimOverlay.invalidate(event);
        }

        if (points.isEmpty() || (!drawTrajectory && !active.artillery)) return;
        var style = active.artillery ? elevation : trajectory;
        int color = style.argb(1, 0x84defc);
        int stride = Math.max(1, Math.ceilDiv(points.size(), settings.trajectoryBudget()));
        int visualStride = level >= 3 || active.artillery ? stride : Math.max(3, 3 * stride);
        for (int i = visualStride - 1; i < points.size() - 1; i += visualStride)
            marker(event, points.get(i), "·", color, style);
        Vec3 end = points.getLast();
        if (!active.artillery && active.source != Source.TACZ_SAMPLE && (cache.cue == null || !tracking)) {
            Vec3 label = end;
            if (cache.blocked) {
                Vec3 previous = points.size() > 1 ? points.get(points.size() - 2) : active.origin;
                label = end.add(previous.subtract(end).normalize().scale(.12)).add(0, .08, 0);
            }
            marker(event, label, cache.endpoint, cache.blocked ? style.argb(1, 0xffa277) : color, style);
        }
        if (level >= 4 && !cache.blocked && active.spread > 0) {
            double spread = end.distanceTo(active.origin) * active.spread;
            Vec3 side = active.direction.cross(new Vec3(0, 1, 0)).normalize();
            Vec3 up = side.cross(active.direction).normalize();
            marker(event, end.add(side.scale(spread)), "·", color, style);
            marker(event, end.subtract(side.scale(spread)), "·", color, style);
            marker(event, end.add(up.scale(spread)), "·", color, style);
            marker(event, end.subtract(up.scale(spread)), "·", color, style);
        }
        BUFFER.endBatch();
    }

    private static void invalidate(RenderLevelStageEvent event) {
        cache = null;
        AimOverlay.invalidate(event);
    }

    private static boolean sameWeapon(Weapon previous, Weapon current) {
        // 同类堆栈的已装填箭或适配器机制发生变化时，不能沿用旧武器的标记。
        return previous.artillery == current.artillery && previous.item == current.item
                && previous.flight.mechanism() == current.flight.mechanism()
                && previous.flight.inheritsMotion() == current.flight.inheritsMotion() && previous.source == current.source;
    }

    private static boolean changedLaunch(Weapon previous,Weapon next) {
        return previous.origin.distanceToSqr(next.origin)>.16 || previous.direction.dot(next.direction)<.9991
                || !previous.flight.physics().equals(next.flight.physics()) || !previous.inherited.equals(next.inherited);
    }

    private static Vec3 idealLead(Weapon weapon,dev.arglasses.scan.Targets.Observation selected,Vec3 targetPoint) {
        if(selected==null || targetPoint==null || !selected.visible()) return null;
        // 角度解的终点只供瞄点参考，碰撞和弹着点仍由独立的世界取样确认。
        var dynamics = weapon.flight.physics();
        var flight = new RealtimeIntercept.Flight(dynamics.muzzleSpeed(), dynamics.gravity(), dynamics.drag(),
                0, weapon.flight.maxTicks(), 512);
        var launch = new RealtimeIntercept.Launch(weapon.origin, weapon.direction, weapon.inherited, flight);
        var target = dev.arglasses.scan.Targets.ballisticMotion(selected.entity).orElse(
                new RealtimeIntercept.Motion(targetPoint, selected.motion(), Vec3.ZERO, 0));
        return BallisticPredictor.intercept(launch, target)
                .map(solution -> weapon.origin.add(solution.direction().scale(weapon.origin.distanceTo(solution.intercept()))))
                .orElse(null);
    }

    public static boolean ready(Minecraft mc) {
        return mc.level != null && mc.player != null && Equipment.kind(Equipment.worn(mc.player)) != null
                && !reverseCamera(mc) && readWeapon(mc, true) != null;
    }

    public static String source(Minecraft mc) {
        if (mc.player==null) return "—";
        Weapon weapon=readWeapon(mc,true);
        if (weapon==null) return "—";
        if (weapon.source == Source.TACZ_SAMPLE) return "TaCZ / measured shot";
        if (weapon.item.is(Items.BOW)) return "Minecraft / Bow";
        if (weapon.item.is(Items.CROSSBOW)) return "Minecraft / Crossbow";
        if (weapon.item.is(Items.TRIDENT)) return "Minecraft / Trident";
        return weapon.source == Source.VANILLA ? "Minecraft / thrown" : "ARGlasses / adapter";
    }

    private static boolean reverseCamera(Minecraft mc) {
        // 正面第三人称摄像机朝向持枪者，中心像素不等于武器朝向。
        return mc.options.getCameraType() == net.minecraft.client.CameraType.THIRD_PERSON_FRONT;
    }

    private static Vec3 inheritance(net.minecraft.client.player.LocalPlayer player) {
        return player.getDeltaMovement().multiply(1,player.onGround()?0:1,1);
    }

    private static Weapon readWeapon(Minecraft mc, boolean artillery) {
        var player = mc.player;
        if (reverseCamera(mc)) return null;
        if (artillery) {
            var mount = Ballistics.mount(player);
            if (mount.isPresent()) {
                var raised = mount.get();
                return new Weapon(ItemStack.EMPTY, raised.flight(), raised.origin(), raised.direction().normalize(), true, 0,
                        raised.launchInheritance(), Source.REGISTERED_WEAPON);
            }
        }
        if(player.getVehicle()!=null || player.isScoping()
                || dev.arglasses.compat.Compatibility.aimOwnership(mc)==dev.arglasses.compat.Compatibility.Decision.SUSPEND) return null;
        ItemStack weapon = player.isUsingItem() ? player.getUseItem() : player.getMainHandItem();
        int charge = player.isUsingItem() ? player.getTicksUsingItem() : 0;
        var measured = TaczProjectileSamples.launch(player, weapon);
        if (measured.isPresent()) {
            var shot = measured.get();
            var sample = shot.parameters();
            int life = Math.min(72, sample.lifetime());
            var raw = new Ballistics.Flight(Ballistics.Mechanism.FLIGHT,
                    new Ballistics.Parameters(sample.speed(), sample.gravity(), sample.drag()), life, false);
            var flight = environmental(mc, shot.ammo(), Source.TACZ_SAMPLE, shot.origin(), raw);
            return flight == null ? null : new Weapon(weapon, flight, shot.origin(), shot.direction(), false, 0,
                    Vec3.ZERO, Source.TACZ_SAMPLE);
        }
        boolean bow = weapon.is(Items.BOW);
        if (bow && !arrow(player.getProjectile(weapon)) && !player.isCreative()) return null;
        var vanilla = ARROW_WEAPONS.parameters(weapon, charge);
        if (vanilla.isEmpty() && dev.arglasses.compat.Compatibility.aimOwnership(mc)
                != dev.arglasses.compat.Compatibility.Decision.PASS) return null;
        var source = vanilla.isPresent() ? Source.VANILLA : Source.REGISTERED_WEAPON;
        var flight = vanilla.map(p -> new Ballistics.Flight(Ballistics.Mechanism.FLIGHT, p, 48, bow || !weapon.is(Items.CROSSBOW)))
                .or(() -> Ballistics.flight(player, weapon, charge)).filter(Ballistics.Flight::canPredict);
        if (flight.isEmpty()) return null;
        Vec3 origin = player.getEyePosition().add(0, -.1, 0);
        if (source == Source.VANILLA) {
            flight = Optional.ofNullable(environmental(mc, projectile(weapon, player.getProjectile(weapon)), source, origin, flight.get()));
            if (flight.isEmpty()) return null;
        }
        float pitch = player.getXRot();
        Vec3 direction = player.getLookAngle();
        if (weapon.is(Items.SPLASH_POTION) || weapon.is(Items.LINGERING_POTION) || weapon.is(Items.EXPERIENCE_BOTTLE)) {
            // 原版 shootFromRotation 使用输入俯仰计算水平分量，只在纵轴应用抛射偏角。
            direction = new Vec3(direction.x, -Math.sin(Math.toRadians(pitch - 20)), direction.z).normalize();
        }
        return new Weapon(weapon, flight.get(), origin, direction, false, vanilla.isPresent() ? SPREAD : 0,
                flight.get().inheritsMotion() ? inheritance(player) : Vec3.ZERO, source);
    }

    private static Ballistics.Flight environmental(Minecraft mc, ResourceLocation projectile, Source source,
                                                    Vec3 origin, Ballistics.Flight flight) {
        var context = new PhysicsEnvironmentAdapter.Context(mc.level, source, projectile, origin);
        return BallisticPredictor.gravityAndDrag(context, flight.physics(), flight.maxTicks())
                .map(physics -> new Ballistics.Flight(flight.mechanism(), physics, flight.maxTicks(), flight.inheritsMotion()))
                .orElse(null);
    }

    private static ResourceLocation projectile(ItemStack weapon, ItemStack ammo) {
        if (weapon.is(Items.BOW)) return ResourceLocation.withDefaultNamespace(ammo.is(Items.SPECTRAL_ARROW) ? "spectral_arrow" : "arrow");
        if (weapon.is(Items.CROSSBOW)) {
            var contents = weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).getItems();
            return ResourceLocation.withDefaultNamespace(!contents.isEmpty() && contents.getFirst().is(Items.SPECTRAL_ARROW)
                    ? "spectral_arrow" : "arrow");
        }
        if (weapon.is(Items.SPLASH_POTION) || weapon.is(Items.LINGERING_POTION)) return ResourceLocation.withDefaultNamespace("potion");
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(weapon.getItem());
    }

    private static Cache trace(Minecraft mc, Weapon weapon, dev.arglasses.scan.Targets.Observation target, int level, int ticks, boolean predictLead) {
        var player = mc.player;
        var physics = weapon.flight.physics();
        Vec3 origin = weapon.origin;
        Vec3 point = origin;
        Vec3 inherited=weapon.inherited;
        Vec3 velocity = weapon.direction.scale(physics.muzzleSpeed()).add(inherited);
        var points = new ArrayList<Vec3>(ticks);
        boolean blocked = false;
        boolean hitTrackedEntity = false;
        double lastTick = 0;
        var cell = new BlockPos.MutableBlockPos();
        for (int tick = 0; tick < ticks; tick++) {
            cell.set(point.x, point.y, point.z);
            if (!mc.level.hasChunkAt(cell) || mc.level.getFluidState(cell).is(FluidTags.WATER)) {
                points.clear();
                break;
            }
            Vec3 next = point.add(velocity);
            if (!mc.level.hasChunkAt(cell.set(next.x, next.y, next.z))) {
                points.clear();
                break;
            }
            var hit = mc.level.clip(new ClipContext(point, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, player));
            Vec3 limit = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : next;
            var entityHit = ProjectileUtil.getEntityHitResult(mc.level, player, point, limit,
                    new AABB(point, limit).inflate(.4), candidate -> candidate instanceof LivingEntity living
                            && living.isAlive() && living.isPickable() && !living.isInvisibleTo(player)
                            && (target == null || candidate != target.entity), .15f);
            Vec3 collision = entityHit != null ? entityHit.getLocation() : limit;
            double segmentFraction = point.distanceTo(collision) / Math.max(.00001, point.distanceTo(next));
            lastTick = tick + segmentFraction;
            if (target != null && target.entity.isPickable()) {
                Vec3 startOffset=target.projectedOffset(tick);
                Vec3 endOffset=target.projectedOffset(tick+segmentFraction);
                var localHit = target.entity.getBoundingBox().inflate(.15).clip(point.subtract(startOffset), collision.subtract(endOffset));
                if (localHit.isPresent()) {
                    Vec3 localEnd = collision.subtract(endOffset), localStart = point.subtract(startOffset);
                    double fraction = localStart.distanceTo(localHit.get()) / Math.max(.00001, localStart.distanceTo(localEnd));
                    points.add(point.lerp(collision, Math.clamp(fraction, 0, 1)));
                    lastTick = tick + segmentFraction * Math.clamp(fraction, 0, 1);
                    blocked = true;
                    hitTrackedEntity = true;
                    break;
                }
            }
            if (entityHit != null) {
                points.add(collision);
                blocked = true;
                break;
            }
            if (hit.getType() == HitResult.Type.BLOCK) {
                if (mc.level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER)) points.clear();
                else points.add(hit.getLocation());
                blocked = true;
                break;
            }
            points.add(next);
            point = next;
            velocity = Ballistics.stepVelocity(velocity, physics);
        }

        long time = mc.level.getGameTime();
        Vec3 targetPoint = target == null ? null : target.entity.position().add(0, target.entity.getBbHeight() * .5, 0);
        GameIntercept.Arcs arcs = null;
        FlightCue.Sample cue = null;
        if (targetPoint != null && !points.isEmpty()) {
            Vec3 movement = target.motion();
            if (weapon.artillery) {
                arcs = GameIntercept.arcs(origin, targetPoint, movement, inherited, physics, ticks).orElse(null);
            } else {
                cue = hitTrackedEntity ? new FlightCue.Sample(points.getLast(), lastTick)
                        : FlightCue.onMovingPlane(origin,points,lastTick,targetPoint,target::projectedOffset);
            }
        }

        long distance = points.isEmpty() ? 0 : Math.round(origin.distanceTo(points.getLast()));
        return new Cache(mc.level, time, weapon, target == null ? null : target.entity, level, points, blocked, lastTick,
                cue, arcs, targetPoint, (blocked ? "× " : "⊙ ") + distance + "m",hitTrackedEntity && weapon.source != Source.TACZ_SAMPLE, !predictLead || cue == null ? null : idealLead(weapon,target,targetPoint));
    }

    private static void marker(RenderLevelStageEvent event, Vec3 at, String symbol, int color, Transform style) {
        var font = Minecraft.getInstance().font;
        Vec3 adjusted = at.add(style.x() * 0.008, -style.y() * 0.008, 0);
        HologramRenderer.world(event.getPoseStack(), event.getCamera(), adjusted, 0.026f * style.scale(), style.panel(), () ->
                font.drawInBatch(symbol, -font.width(symbol) * .5f, -3, color, false, event.getPoseStack().last().pose(),
                        BUFFER, Font.DisplayMode.NORMAL, Math.round(style.background() * 34) << 24 | 0x072130,
                        LightTexture.FULL_BRIGHT));
    }
}
