package dev.arglasses.combat;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = ARGlasses.ID)
public final class CombatEvents {
    private record HealthBefore(net.minecraft.world.damagesource.DamageSource source, float health) {}
    private static final Map<LivingEntity, HealthBefore> HEALTH_BEFORE = new WeakHashMap<>();
    private record Critical(int target, long tick) {}
    private static final int MAX_SIGNALS_PER_TICK = 20;
    private record DispatchBudget(long tick, int sent) {}
    private static final Map<ServerPlayer, DispatchBudget> BUDGETS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Critical> CRITICALS = new WeakHashMap<>();
    private static final double RANGE_SQ = 24 * 24;

    private CombatEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void critical(CriticalHitEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CRITICALS.remove(player);
        if (eligible(player) && event.isCriticalHit()) {
            CRITICALS.put(player, new Critical(event.getTarget().getId(), player.level().getGameTime()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeDamage(LivingDamageEvent.Pre event) {
        LivingEntity target = event.getEntity();
        if (target.level() instanceof ServerLevel) {
            HEALTH_BEFORE.put(target, new HealthBefore(event.getSource(), target.getHealth()));
        }
    }

    @SubscribeEvent
    public static void damage(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel)) return;
        var source = event.getSource();
        var before = HEALTH_BEFORE.remove(target);
        float amount = before != null && before.source == source && Float.isFinite(event.getNewDamage())
                ? Math.min(event.getNewDamage(), before.health - target.getHealth()) : event.getNewDamage();
        if (!Float.isFinite(amount) || amount <= 0) return;
        boolean critical = false;
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof ServerPlayer player) {
            var hit = CRITICALS.remove(player);
            critical = hit != null && hit.tick == target.level().getGameTime() && hit.target == target.getId();
        }
        publish(target, critical ? CombatSignal.CRITICAL : CombatSignal.DAMAGE, amount, source.getEntity());
        if (target instanceof ServerPlayer victim && eligible(victim)) {
            Vec3 sourcePos = source.getSourcePosition();
            if (sourcePos == null) return;
            // Only a normalized bearing goes to the victim, including for hidden sources.
            Vec3 heading = sourcePos.subtract(victim.position()).multiply(1, 0, 1);
            if (heading.lengthSqr() > 1e-6 && reserve(victim)) {
                PacketDistributor.sendToPlayer(victim, new CombatSignal(victim.getId(), CombatSignal.INCOMING, amount,
                        heading.normalize()));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void heal(LivingHealEvent event) {
        LivingEntity target = event.getEntity();
        float effective = Math.min(event.getAmount(), target.getMaxHealth() - target.getHealth());
        if (Float.isFinite(effective) && effective > 0) publish(target, CombatSignal.HEAL, effective, null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void killed(LivingDeathEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel level)
                || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || player == target || !eligible(player) || !visible(player, target)
                || !level.getChunkSource().chunkMap.getPlayersWatching(target).contains(player)) return;
        if (reserve(player)) PacketDistributor.sendToPlayer(player, signal(target, CombatSignal.KILL, 0));
    }

    private static void publish(LivingEntity target, int kind, float amount, net.minecraft.world.entity.Entity attacker) {
        if (!(target.level() instanceof ServerLevel level)) return;
        var packet = signal(target, kind, amount);
        if (target instanceof ServerPlayer victim && eligible(victim) && kind == CombatSignal.HEAL && reserve(victim)) {
            PacketDistributor.sendToPlayer(victim, packet);
        }
        for (ServerPlayer viewer : level.getChunkSource().chunkMap.getPlayersWatching(target)) {
            if (!eligible(viewer) || (target instanceof Player && viewer != attacker) || !visible(viewer, target)) continue;
            if (reserve(viewer)) PacketDistributor.sendToPlayer(viewer, packet);
        }
    }

    private static boolean reserve(ServerPlayer viewer) {
        long tick = viewer.level().getGameTime();
        var previous = BUDGETS.get(viewer);
        int sent = previous == null || previous.tick != tick ? 0 : previous.sent;
        if (sent >= MAX_SIGNALS_PER_TICK) return false;
        BUDGETS.put(viewer, new DispatchBudget(tick, sent + 1));
        return true;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && Equipment.kind(Equipment.worn(player)) != null;
    }

    private static boolean visible(ServerPlayer viewer, LivingEntity target) {
        return viewer != target && viewer.distanceToSqr(target) <= RANGE_SQ && !target.isInvisibleTo(viewer)
                && viewer.hasLineOfSight(target);
    }

    private static CombatSignal signal(LivingEntity target, int kind, float amount) {
        return new CombatSignal(target.getId(), kind, amount, target.position().add(0, target.getBbHeight() + 0.38, 0));
    }
}
