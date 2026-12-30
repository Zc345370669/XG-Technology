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
    // 同一刻的嵌套伤害必须按来源匹配，未成对回调不能跨刻滞留。
    private static final Map<LivingEntity,java.util.ArrayDeque<HealthBefore>> HEALTH_BEFORE=new java.util.IdentityHashMap<>();
    private record Recipient(ServerPlayer viewer,LivingEntity mob,int flags){}
    /** 限流只延迟弹字，不影响世界伤害。按首次入队顺序发送，热点目标不能挤掉早先的排队项。 */
    private static final Map<Recipient,Burst> pending=new java.util.LinkedHashMap<>();
    private static final class Burst {
        final ServerLevel level;
        final long created;
        double damage;
        Burst(ServerLevel level){this.level=level;created=level.getGameTime();}
    }

    /**
     * 同一观察者、目标、类别合并。最多跨八刻保留，补发前复核追踪与视线。
     * 离线、换维度、移出兴趣范围时直接丢弃，绝不向旧观察者发送新坐标。
     */
    @SubscribeEvent public static void flush(net.neoforged.neoforge.event.tick.ServerTickEvent.Post tick){
        HEALTH_BEFORE.clear();
        CombatTotals.flush();
        var it=pending.entrySet().iterator();
        while(it.hasNext()){
            var row=it.next();
            var k=row.getKey();
            var b=row.getValue();
            long age=b.level.getGameTime()-b.created;
            if(age>8||age<0||k.viewer.level()!=b.level||k.mob.level()!=b.level||k.viewer.isRemoved()
                    ||k.mob.isRemoved()||!eligible(k.viewer)){it.remove();continue;}
            if(!reserve(k.viewer))continue;
            it.remove();
            if(age>0&&(!visible(k.viewer,k.mob)||!b.level.getChunkSource().chunkMap.getPlayersWatching(k.mob).contains(k.viewer)))continue;
            PacketDistributor.sendToPlayer(k.viewer,CombatSignal.identified(k.mob,k.flags,(float)b.damage,0,CombatTotals.next()));
        }
    }
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){
        CombatTotals.clear();pending.clear();HEALTH_BEFORE.clear();BUDGETS.clear();CRITICALS.clear();
    }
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
            HEALTH_BEFORE.computeIfAbsent(target,key->new java.util.ArrayDeque<>()).push(new HealthBefore(event.getSource(), target.getHealth()));
        }
    }

    @SubscribeEvent
    public static void damage(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel)) return;
        var source = event.getSource();
        var stack=HEALTH_BEFORE.get(target);
        if(stack==null)return;
        while(!stack.isEmpty()&&stack.peek().source!=source)stack.pop();
        if(stack.isEmpty())return;
        var before=stack.pop();
        // 只累计实际扣除的红心数值（1 点为半颗心），护盾吸收和致死溢出均排除。
        float amount=Math.min(event.getNewDamage(),before.health-target.getHealth());
        boolean critical = false;
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof ServerPlayer player) {
            var hit = CRITICALS.remove(player);
            critical = hit != null && hit.tick == target.level().getGameTime() && hit.target == target.getId();
        }
        if (!Float.isFinite(amount) || amount <= 0) return;
        var owner=source.getEntity();
        if(!(owner instanceof ServerPlayer)&&source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile shot
                ){
            if(shot.getOwner() instanceof ServerPlayer operator)owner=operator;
            else if(owner==null||owner==shot){
                var operator=dev.arglasses.arsenal.ArsenalMissions.creditedOperator((ServerLevel)target.level(),shot);
                if(operator!=null)owner=operator;
            }
        }
        // 先按服务端归属记账。观察距离、视线及客户端开关只影响下发。
        if(owner instanceof ServerPlayer player)CombatTotals.record(player,target,amount);
        int type=source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)?CombatSignal.BLAST:
            source.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)?CombatSignal.BURN:
            source.getDirectEntity()!=null&&!net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getKey(source.getDirectEntity().getType()).getNamespace().equals("minecraft")?CombatSignal.TECH:
            source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)?CombatSignal.PROJECTILE:0;
        publish(target,(critical?CombatSignal.CRITICAL:CombatSignal.DAMAGE)|type,amount,owner);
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
            if(kind==CombatSignal.HEAL){
                if(reserve(viewer))PacketDistributor.sendToPlayer(viewer,packet);
            }else{
                var key=new Recipient(viewer,target,kind|(viewer==attacker?0:CombatSignal.OTHER));
                if(pending.size()<4096||pending.containsKey(key))pending.computeIfAbsent(key,k->new Burst(level)).damage+=amount;
            }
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

    static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && Equipment.kind(Equipment.worn(player)) != null;
    }

    static boolean visible(ServerPlayer viewer, LivingEntity target) {
        return viewer != target && viewer.distanceToSqr(target) <= RANGE_SQ && !target.isInvisibleTo(viewer)
                && viewer.hasLineOfSight(target);
    }

    private static CombatSignal signal(LivingEntity target, int kind, float amount) {
        return new CombatSignal(target.getId(), kind, amount, target.position().add(0, target.getBbHeight() + 0.38, 0));
    }
}
