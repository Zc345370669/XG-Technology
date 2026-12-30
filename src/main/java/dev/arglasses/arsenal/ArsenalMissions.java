package dev.arglasses.arsenal;

import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalNetwork.Reply;
import dev.arglasses.arsenal.ArsenalNetwork.Request;
import dev.arglasses.arsenal.ArsenalNetwork.State;
import dev.arglasses.arsenal.game.TaczProjection;
import dev.arglasses.arsenal.game.SuperbProjection;
import dev.arglasses.arsenal.game.ProjectionAdapter;
import dev.arglasses.core.smart.PlayerTech;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** 每个服务端只在游戏线程管理任务、原版弹丸和接收者。重启不恢复活跃攻击。 */
@EventBusSubscriber(modid=ARGlasses.ID)
public final class ArsenalMissions {
    private static final String SHOT_KEY = "XGArsenalMission";
    private static final List<String> CLAIM_SYSTEMS=List.of("ftbchunks","openpartiesandclaims","griefdefender",
            "flan","claimit","chunk_claim","claim_chunk","global_protection");
    private static final Map<MinecraftServer, Runtime> SERVERS = new HashMap<>();

    private record Shot(Projectile entity,long expiredAt) {}
    private static final class Mission {
        final UUID id=UUID.randomUUID(), owner;
        // 同 UUID 重连或重生也不能继承旧连接仍在飞行的弹体。
        final ServerPlayer operator;
        final ServerLevel level;
        final long created;
        final BlockPos center;
        final int radius;
        final List<ArsenalPlan.Unit> units;
        final List<Shot> shots=new ArrayList<>();
        final int[] nextFire;
        final int[] targets, emitted;
        final java.util.BitSet bombAttempted=new java.util.BitSet();
        int stop=-1;
        boolean cancelled;

        Mission(ServerPlayer player,BlockPos center,int radius,List<ArsenalPlan.Unit> units) {
            operator=player;owner=player.getUUID();level=player.serverLevel();created=level.getGameTime();
            this.center=center.immutable(); this.radius=radius;this.units=units;
            nextFire=new int[units.size()];
            targets=new int[units.size()];
            emitted=new int[units.size()];
        }
        int age() { return (int)(level.getGameTime()-created); }
        State state(Reply kind) { return new State(kind,id,owner,level.dimension().location(),center,radius,age(),stop,units); }
        void finish(boolean interrupted) {
            if (stop>=0) return;
            stop=age();cancelled=interrupted;
            // 主动中止与失去授权同样回收在途弹体。自然结束允许已发射弹体按原寿命结算。
            if(interrupted)discardPending();
            if (Boolean.getBoolean("arglasses.arsenalFieldQa"))
                com.mojang.logging.LogUtils.getLogger().info("CP7 stop {} cancelled={} remaining={}",id,interrupted,shots.stream().filter(s->!s.entity().isRemoved()).count());
        }
        void discardPending() {
            for (var shot:shots) shot.entity().discard();
            shots.clear();
        }
    }

    private static final class Runtime {
        final Map<UUID,Mission> tasks=new LinkedHashMap<>();
        // Only for already registered host objects. No snapshot, placement or task execution.
        final Map<UUID,Mission> pending=new HashMap<>();
        final Map<UUID,Long> cooldown=new HashMap<>(), requests=new HashMap<>();
        boolean claimSystem;
        Runtime() { claimSystem=CLAIM_SYSTEMS.stream().anyMatch(id->ModList.get().isLoaded(id)); }
    }

    private ArsenalMissions() {}

    static void request(ServerPlayer player,Request data) {
        var runtime=SERVERS.computeIfAbsent(player.server,server->new Runtime());
        long now=clock(player.server);
        long last=runtime.requests.getOrDefault(player.getUUID(),Long.MIN_VALUE/2);
        // 紧急中止不能被刚发出的 START 限流吞掉。重复中止没有可操作的活动任务。
        if (now-last<4 && data.action()!=ArsenalNetwork.Action.CANCEL) return;
        runtime.requests.put(player.getUUID(),now);
        if (data.action()==ArsenalNetwork.Action.CANCEL) {
            runtime.tasks.values().stream().filter(m->m.owner.equals(player.getUUID()) && m.stop<0)
                    .reduce((older,newer)->newer).ifPresent(m->{m.finish(true);broadcast(m,Reply.SNAPSHOT);send(player,State.reply(Reply.CANCELLED,0));});
            return;
        }
        Reply denied=admission(player,data,runtime,now);
        if (denied!=null) {
            long until=runtime.cooldown.getOrDefault(player.getUUID(),now);
            send(player,State.reply(denied,denied==Reply.COOLDOWN?(int)Math.max(0,until-now):0));
            return;
        }

        int tech=PlayerTech.level(player,PlayerTech.Module.POWER);
        int duration=Math.min(ArsenalConfig.MAX_DURATION.get(),160+Math.min(8,tech)*17);
        int budget=Math.min(ArsenalConfig.MAX_UNITS.get(),4+Math.min(8,tech));
        var visible=new java.util.LinkedHashSet<>(data.visibleModels());
        var catalog=ProjectionPool.available(visible,ArsenalConfig.TYPE_MASK.get());
        var roster=ArsenalPlan.create(player.getRandom(),budget,duration,data.radius(),ArsenalConfig.TYPE_MASK.get(),data.formation(),catalog);
        if (roster.isEmpty()) { send(player,State.reply(Reply.UNAVAILABLE,0));return; }
        var occupied = new ArrayList<ProjectionLayout.Reservation>();
        Vec3 center = Vec3.atCenterOf(data.point());
        for (var task : runtime.tasks.values()) {
            if (task.level != player.serverLevel() || center.distanceToSqr(Vec3.atCenterOf(task.center)) > 1536 * 1536) continue;
            for (var unit : task.units) occupied.add(new ProjectionLayout.Reservation(unit, Vec3.atCenterOf(task.center), task.age(), task.stop));
        }
        boolean measuring = Boolean.getBoolean("arglasses.arsenalVehicleQa");
        long layoutStart = measuring ? System.nanoTime() : 0;
        var units = ProjectionLayout.assign(player, center, data.radius(), duration, roster, occupied);
        if (units.isEmpty()) { send(player,State.reply(Reply.REGION,0));return; }
        if (measuring) com.mojang.logging.LogUtils.getLogger().info(
                "STAGE40 layout accepted {}/{} in {} microseconds {}", units.size(), roster.size(),
                (System.nanoTime()-layoutStart)/1000,
                units.stream().map(u -> u.content() + " " + u.route().anchor()).toList());
        int cost=player.isCreative() && ArsenalConfig.CREATIVE_FREE.get()?0:ArsenalConfig.COST.get();
        if (player.getInventory().items.stream().filter(stack->stack.is(Items.REDSTONE))
                .mapToInt(net.minecraft.world.item.ItemStack::getCount).sum()<cost) {
            send(player,State.reply(Reply.RESOURCE,cost));return;
        }
        debit(player,cost);
        var mission=new Mission(player,data.point(),data.radius(),units);
        runtime.tasks.put(mission.id,mission);
        runtime.cooldown.put(player.getUUID(),now+ArsenalConfig.COOLDOWN.get());
        send(player,State.reply(Reply.STARTED,units.size()));
        broadcast(mission,Reply.SNAPSHOT);
    }

    private static Reply admission(ServerPlayer player,Request data,Runtime runtime,long now) {
        if (!ArsenalConfig.ENABLED.get()) return Reply.UNAVAILABLE;
        if (!eligible(player)) return Reply.EQUIPMENT;
        int limit=1+Math.min(2,PlayerTech.level(player,PlayerTech.Module.POWER)/4);
        if (runtime.tasks.size()>=ArsenalConfig.MAX_TASKS.get()
                || runtime.tasks.values().stream().filter(m->m.owner.equals(player.getUUID())).count()>=limit) return Reply.BUSY;
        if (runtime.cooldown.getOrDefault(player.getUUID(),now)>now) return Reply.COOLDOWN;
        var level=player.serverLevel();
        if(level.isInWorldBounds(data.point()) && !level.hasChunkAt(data.point())) return Reply.UNLOADED;
        if (data.radius()<ArsenalConfig.MIN_AREA.get() || data.radius()>ArsenalConfig.maxArea()
                || !region(player,data.point(),data.radius())) return Reply.REGION;

        if(!loadedArea(level,data.point(),data.radius())) return Reply.UNLOADED;
        Vec3 origin=player.getEyePosition();
        if (data.source()==ArsenalNetwork.Source.BIRD) {
            if (!(level.getEntity(data.bird()) instanceof ReconBirdEntity bird)
                    || !BirdCommandService.controlAuthorized(player,bird)) return Reply.REGION;
            origin=bird.getEyePosition();
        }
        Vec3 centered=Vec3.atCenterOf(data.point());
        if (origin.distanceToSqr(centered)>ArsenalConfig.range(data.source())*ArsenalConfig.range(data.source())) return Reply.REGION;
        if (data.source()!=ArsenalNetwork.Source.MAP) {
            // 校验可见的方块表面。把视线压到实心方块中心，会在浅角度提前撞到相邻地面。
            for(int i=0,n=(int)Math.ceil(origin.distanceTo(centered));i<=n;i++) if(!level.hasChunkAt(BlockPos.containing(origin.lerp(centered,i/(double)Math.max(n,1))))) return Reply.REGION;
            if (!visibleSurface(player,origin,data.point(),centered)) return Reply.REGION;
        }
        return null;
    }

    private static boolean visibleSurface(ServerPlayer player,Vec3 origin,BlockPos block,Vec3 center) {
        var level=player.serverLevel();
        for (var face:net.minecraft.core.Direction.values()) {
            Vec3 sample=center.add(face.getStepX()*.499,face.getStepY()*.499,face.getStepZ()*.499);
            var hit=level.clip(new ClipContext(origin,sample,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,player));
            if (hit.getType()!=HitResult.Type.MISS && hit.getBlockPos().equals(block)) return true;
        }
        return false;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && Equipment.canEquip(Equipment.worn(player));
    }

    private static boolean region(ServerPlayer player,BlockPos center,int radius) {
        ServerLevel level=player.serverLevel();
        int margin=(int)Math.ceil(radius*1.25)+2;
        var minimum=center.offset(-margin,0,-margin);
        var maximum=center.offset(margin,18,margin);
        if (!level.isInWorldBounds(center) || !level.hasChunkAt(center)
                || (level.getBlockState(center).getCollisionShape(level,center).isEmpty() && level.getFluidState(center).isEmpty())
                || maximum.getY()>=level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(minimum) || !level.getWorldBorder().isWithinBounds(maximum)
                || !allowed(player,center,ArsenalPermission.Check.START)) return false;
        return true;
    }

    static boolean loadedArea(ServerLevel level, BlockPos center,int radius) {
        int margin=(int)Math.ceil(radius*1.25)+2;
        var minimum=center.offset(-margin,0,-margin);
        var maximum=center.offset(margin,0,margin);
        for (int x=minimum.getX()>>4;x<=maximum.getX()>>4;x++)
            for (int z=minimum.getZ()>>4;z<=maximum.getZ()>>4;z++)
                if (!level.hasChunk(x,z)) return false;
        return true;
    }

    private static boolean allowed(ServerPlayer player,BlockPos point,ArsenalPermission.Check check) {
        var level=player.serverLevel();
        return level.hasChunkAt(point) && level.getWorldBorder().isWithinBounds(point)
                && player.mayInteract(level,point)
                && !NeoForge.EVENT_BUS.post(new ArsenalPermission(player,point,check)).isCanceled();
    }

    private static long clock(MinecraftServer server) { return server.overworld().getGameTime(); }

    private static void debit(ServerPlayer player,int remaining) {
        for (var stack:player.getInventory().items) {
            if (remaining==0) break;
            if (!stack.is(Items.REDSTONE)) continue;
            int amount=Math.min(remaining,stack.getCount());stack.shrink(amount);remaining-=amount;
        }
        player.getInventory().setChanged();
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        var runtime=SERVERS.get(server);
        if (runtime==null) return;
        if (server.getTickCount()%120==0) {
            long now=clock(server);
            runtime.cooldown.values().removeIf(time->time<=now);
            runtime.requests.values().removeIf(time->time+60<now);
        }
        runtime.pending.values().removeIf(m->{
            if(invalid(m,server.getPlayerList().getPlayer(m.owner),m.age())) m.discardPending();
            else prune(m);
            return m.shots.isEmpty();
        });
        Iterator<Mission> it=runtime.tasks.values().iterator();
        while (it.hasNext()) {
            Mission mission=it.next();
            var owner=server.getPlayerList().getPlayer(mission.owner);
            int age=mission.age();
            int naturalEnd=mission.units.stream().mapToInt(ArsenalPlan.Unit::doneFiring).max().orElse(0);
            if (invalid(mission,owner,age)) {
                mission.discardPending();
                if(mission.stop<0){mission.finish(true);broadcast(mission,Reply.SNAPSHOT);}
            }
            if (age>=naturalEnd && mission.stop<0) {
                mission.finish(false);
                if (owner!=null) send(owner,State.reply(Reply.COMPLETE,0));
            }
            prune(mission);
            if (mission.stop>=0 && age>=mission.stop+ArsenalPlan.EXIT) {
                if(!mission.shots.isEmpty()) runtime.pending.put(mission.id,mission);
                broadcast(mission,Reply.REMOVED);it.remove();continue;
            }
            if (mission.stop<0 && !runtime.claimSystem && ArsenalConfig.PROJECTILES.get() && owner!=null) fire(mission,owner,age);
            if (age%20==0) broadcast(mission,Reply.SNAPSHOT);
        }
    }

    private static boolean invalid(Mission mission,ServerPlayer owner,int age) {
        return owner!=mission.operator || owner.isRemoved() || owner.hasDisconnected() || !eligible(owner) || owner.serverLevel()!=mission.level
                    || !ArsenalConfig.ENABLED.get() || !mission.level.hasChunkAt(mission.center) || (age%10==0 && !loadedArea(mission.level,mission.center,mission.radius))
                    || owner.distanceToSqr(Vec3.atCenterOf(mission.center))>Math.pow(Math.max(ArsenalConfig.MAP_RANGE.get(),Math.max(ArsenalConfig.WORLD_RANGE.get(),ArsenalConfig.BIRD_RANGE.get()))+96,2);
    }

    private static void audit(Projectile p,String event,Mission m){
        if(Boolean.getBoolean("arglasses.arsenalFieldQa") && SuperbProjection.nativeBomb(p))
            com.mojang.logging.LogUtils.getLogger().info("CP8 {} uuid={} class={} tick={} stop={} y={} removed={}",
                event,p.getUUID(),p.getClass().getSimpleName(),m.age(),m.stop,p.getY(),p.isRemoved());
    }
    private static void prune(Mission mission) {
            mission.shots.removeIf(shot->{
                if (shot.entity().isRemoved()) {audit(shot.entity(),"removed",mission);return true;}
                if(SuperbProjection.nativeBomb(shot.entity())){
                    audit(shot.entity(),"active",mission);
                    if(!mission.level.hasChunkAt(shot.entity().blockPosition()) || !ArsenalConfig.PROJECTILES.get()){
                        shot.entity().discard();return true;
                    }
                }
                if (mission.level.getGameTime()<shot.expiredAt()) return false;
                shot.entity().discard();return true;
            });
    }

    private static boolean target(ServerPlayer owner,Mission mission,Entity entity) {
        if (!(entity instanceof LivingEntity living) || !(entity instanceof Enemy) || !living.isAlive()
                || living.isAlliedTo(owner) || owner.isAlliedTo(living)) return false;
        var point=Vec3.atCenterOf(mission.center);
        return entity.position().distanceToSqr(point)<=(double)mission.radius*mission.radius
                && allowed(owner,entity.blockPosition(),ArsenalPermission.Check.IMPACT);
    }

    private static void fire(Mission mission,ServerPlayer owner,int age) {
        Vec3 center=Vec3.atCenterOf(mission.center);
        List<LivingEntity> candidates=null;
        for (int index=0;index<mission.units.size();index++) {
            var unit=mission.units.get(index);
            if (unit.phase(age,mission.stop)!=ArsenalPlan.Phase.EXECUTING || age<mission.nextFire[index]) continue;
            ProjectionAdapter adapter=unit.type()==ArsenalPlan.Type.AIR || unit.type()==ArsenalPlan.Type.GROUND
                    ? SuperbProjection.INSTANCE : TaczProjection.INSTANCE;
            var weapon=adapter.weapon(unit.content());
            if (weapon==null || mission.shots.size()+weapon.pellets()>48) continue;
            mission.nextFire[index]=age+weapon.cooldown();
            Vec3 base=center.add(unit.position(age,mission.stop));
            Vec3 body=unit.forward(age,mission.stop);
            if (!ProjectionLayout.viewClear(base,owner.getEyePosition(),owner.getLookAngle(),unit.radius())
                    || !ProjectionLayout.clearToOperate(mission.level,base,unit,age)) continue;
            Vec3 origin=base;
            if (!allowed(owner,BlockPos.containing(origin),ArsenalPermission.Check.ORIGIN)) continue;
            if (candidates==null) candidates=mission.level.getEntitiesOfClass(LivingEntity.class,
                    AABB.ofSize(center,mission.radius*2,mission.radius*2,mission.radius*2),e->target(owner,mission,e));
            if (SuperbProjection.A10.equals(unit.content()) && unit.crossing() && !mission.bombAttempted.get(index)
                    && !candidates.isEmpty() && base.distanceToSqr(center)<=mission.radius*mission.radius
                    && mission.shots.size()+weapon.pellets()<48) {
                mission.bombAttempted.set(index);
                for(var nativeObject:SuperbProjection.INSTANCE.prepareBomb(owner,base,body,mission.id)) {
                    if(nativeObject.isRemoved() || nativeObject.isAddedToLevel() || nativeObject.level()!=mission.level
                            || !allowed(owner,nativeObject.blockPosition(),ArsenalPermission.Check.ORIGIN)) continue;
                    if(mission.level.addFreshEntity(nativeObject)){
                        mission.shots.add(new Shot(nativeObject,mission.level.getGameTime()+200));
                        audit(nativeObject,"join",mission);
                    }
                }
            }
            LivingEntity closest=null;
            double distance=weapon.range()*weapon.range();
            for (var entity:candidates) {
                double next=entity.distanceToSqr(origin);
                if (next>=distance) continue;
                if (unit.type()==ArsenalPlan.Type.AIR && entity.getEyePosition().subtract(base).normalize().dot(body)<.968) continue;
                if (mission.level.clip(new ClipContext(origin,entity.getEyePosition(),ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) continue;
                closest=entity;distance=next;
            }
            if (closest==null) continue;
            Vec3 targetPoint=closest.getEyePosition();
            Vec3 direction=targetPoint.subtract(base).normalize();
            int sequence=unit.rotorcraft()?mission.emitted[index]:age/unit.type().cadence;
            double bank=unit.bank(age);
            for (int pass=0;pass<3;pass++) {
                origin=ProjectionPose.muzzle(unit,base,body,direction,sequence,bank);
                if (unit.type()!=ArsenalPlan.Type.AIR) direction=targetPoint.subtract(origin).normalize();
            }
            if (unit.type()==ArsenalPlan.Type.AIR) {
                direction=ProjectionPose.fireDirection(unit,body,sequence,bank);
            }
            if (!allowed(owner,BlockPos.containing(origin),ArsenalPermission.Check.ORIGIN)
                    || mission.level.clip(new ClipContext(base.add(0,unit.type()==ArsenalPlan.Type.GROUND?.7:0,0),origin,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS
                    || mission.level.clip(new ClipContext(origin,targetPoint,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) continue;
            if (mission.targets[index]!=closest.getId() && unit.type()!=ArsenalPlan.Type.AIR) {
                mission.targets[index]=closest.getId();
                sendNear(mission,origin,new ArsenalNetwork.Aim(mission.id,index,direction));
                mission.nextFire[index]=age+4;
                continue;
            }
            boolean fired=false;
            Vec3 aim=origin.add(direction.scale(origin.distanceTo(targetPoint)));
            for (var shot:adapter.prepare(owner,unit.content(),origin,aim,mission.id,sequence)) {
                if (shot.level()!=mission.level || shot.isRemoved() || shot.isAddedToLevel()) continue;
                if (!mission.level.addFreshEntity(shot)) continue;
                mission.shots.add(new Shot(shot,mission.level.getGameTime()+50));
                fired=true;
            }
            if (fired) {
                mission.emitted[index]++;
                sendNear(mission,origin,new ArsenalNetwork.Fire(mission.id,index,origin,direction));
            }
        }
    }

    private static void sendNear(Mission mission,Vec3 position,net.minecraft.network.protocol.common.custom.CustomPacketPayload packet) {
        for (var player:mission.level.players()) {
            if (player.distanceToSqr(position)<=2048*2048 && player.connection!=null
                    && NetworkRegistry.hasChannel(player.connection,State.TYPE.id())
                    && NetworkRegistry.hasChannel(player.connection,packet.type().id())) {
                PacketDistributor.sendToPlayer(player,packet);
            }
        }
    }

    public static void tagNativeShot(Projectile shot,UUID id) {
        shot.getPersistentData().putUUID(SHOT_KEY,id);
    }

    public static boolean allowsVehicleImpact(ServerLevel level,Projectile shot,HitResult hit) {
        if (hit instanceof EntityHitResult entity) return allowsNativeImpact(level,shot,entity.getEntity());
        var mission=find(level,shot);
        if (mission==null || !ArsenalConfig.PROJECTILES.get()) return false;
        var owner=level.getServer().getPlayerList().getPlayer(mission.owner);
        boolean ok=owner!=null && owner.serverLevel()==level && eligible(owner)
                && hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK
                && hit.getLocation().distanceToSqr(Vec3.atCenterOf(mission.center))<=mission.radius*mission.radius
                && allowed(owner,block.getBlockPos(),ArsenalPermission.Check.IMPACT);
        if(!ok)audit(shot,"denied",mission);
        return ok;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void explosionStart(ExplosionEvent.Start event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getExplosion().getDirectSourceEntity() instanceof Projectile shot)
                || !isMissionShot(shot)) return;
        var mission=find(level,shot);
        var owner=mission==null?null:level.getServer().getPlayerList().getPlayer(mission.owner);
        Vec3 origin=event.getExplosion().center();
        if (owner==null || owner.serverLevel()!=level || !eligible(owner)
                || !ArsenalConfig.PROJECTILES.get()
                || origin.distanceToSqr(Vec3.atCenterOf(mission.center))>mission.radius*mission.radius
                || !allowed(owner,BlockPos.containing(origin),ArsenalPermission.Check.IMPACT)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void explosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getExplosion().getDirectSourceEntity() instanceof Projectile shot)
                || !isMissionShot(shot)) return;
        var active=find(level,shot);
        if(active!=null)audit(shot,"detonate",active);
        event.getAffectedBlocks().clear();
        event.getAffectedEntities().removeIf(entity->!allowsNativeImpact(level,shot,entity));
        if (Boolean.getBoolean("arglasses.arsenalVehicleQa")) com.mojang.logging.LogUtils.getLogger().info(
                "STAGE40 native detonation class={} eligible targets={} affected blocks={}",
                event.getExplosion().getClass().getSimpleName(),event.getAffectedEntities().size(),event.getAffectedBlocks().size());
    }


    /** 仅对当前服务端仍登记、实例一致且未超时的弹体补全归属。不信任复制的标签。 */
    public static ServerPlayer creditedOperator(ServerLevel level,Projectile shot){
        if(!isMissionShot(shot)||shot.level()!=level)return null;
        var mission=find(level,shot);
        if(mission!=null)for(var slot:mission.shots){
            if(slot.entity()==shot&&level.getGameTime()<slot.expiredAt())return level.getPlayerByUUID(mission.owner) instanceof ServerPlayer p?p:null;
        }
        return null;
    }

    public static boolean isMissionShot(Projectile shot) {
        return shot.getPersistentData().hasUUID(SHOT_KEY);
    }

    /** 宿主弹丸的自定义碰撞也要重新检查任务、权限、队伍与区域。 */
    public static boolean allowsNativeImpact(ServerLevel level,Projectile shot,Entity entity) {
        if (shot.isRemoved() || !isMissionShot(shot) || !ArsenalConfig.PROJECTILES.get()) return false;
        var mission=find(level,shot);
        var runtime=SERVERS.get(level.getServer());
        if (mission==null || runtime.claimSystem) return false;
        var owner=level.getServer().getPlayerList().getPlayer(mission.owner);
        return owner!=null && owner.serverLevel()==level && eligible(owner) && target(owner,mission,entity);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void impact(ProjectileImpactEvent event) {
        var shot=event.getProjectile();
        if (!(shot.level() instanceof ServerLevel level) || !shot.getPersistentData().hasUUID(SHOT_KEY)) return;
        var mission=find(level,shot);
        var owner=mission==null?null:level.getServer().getPlayerList().getPlayer(mission.owner);
        if (event.isCanceled() || mission==null || owner==null || owner.serverLevel()!=level
                || !eligible(owner) || !(shot instanceof SuperbProjection.GuardedShell
                    ? allowsVehicleImpact(level,shot,event.getRayTraceResult())
                    : event.getRayTraceResult() instanceof EntityHitResult entityHit && target(owner,mission,entityHit.getEntity()))) {
            event.setCanceled(true);shot.discard();
        }
    }

    @SubscribeEvent
    public static void reload(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof Projectile shot
                && shot.getPersistentData().hasUUID(SHOT_KEY) && find(level,shot)==null) event.setCanceled(true);
    }

    private static Mission find(ServerLevel level,Projectile shot) {
        var runtime=SERVERS.get(level.getServer());
        var mission=runtime==null?null:runtime.tasks.get(shot.getPersistentData().getUUID(SHOT_KEY));
        if(runtime==null || runtime.claimSystem || !ArsenalConfig.ENABLED.get() || !ArsenalConfig.PROJECTILES.get()) return null;
        if(mission==null) mission=runtime.pending.get(shot.getPersistentData().getUUID(SHOT_KEY));
        if(mission==null || mission.level!=level) return null;
        if(mission.stop<0) return mission;
        // A copied tag cannot register a new object after stop.
        for(var pending:mission.shots)
            if(pending.entity()==shot && level.getGameTime()<pending.expiredAt()) return mission;
        return null;
    }

    /** 登出时清理发射物，保留退场快照供同维度的其他观察者收尾。 */
    @SubscribeEvent
    public static void disconnect(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        var runtime=SERVERS.get(owner.server);
        if(runtime==null)return;
        for(var mission:runtime.tasks.values()){
            if(mission.operator!=owner)continue;
            mission.discardPending();
            if(mission.stop<0){
                mission.finish(true);
                broadcast(mission,Reply.SNAPSHOT);
            }
        }
        runtime.pending.values().removeIf(m->{
            if(m.operator!=owner)return false;
            m.discardPending();
            return true;
        });
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        var runtime=SERVERS.remove(event.getServer());
        if (runtime!=null) {
            runtime.tasks.values().forEach(Mission::discardPending);
            runtime.pending.values().forEach(Mission::discardPending);
        }
    }

    private static void broadcast(Mission mission,Reply reply) {
        var state=mission.state(reply);
        for (var player:mission.level.players()) {
            if (player.getUUID().equals(mission.owner) || player.distanceToSqr(Vec3.atCenterOf(mission.center))<=2048*2048) send(player,state);
        }
    }

    private static void send(ServerPlayer player,State state) {
        if (player.connection!=null && !player.hasDisconnected() && NetworkRegistry.hasChannel(player.connection,State.TYPE.id()))
            PacketDistributor.sendToPlayer(player,state);
    }
}
