/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/entity/ReconBirdEntity.java
 *
 * 【架构原则】
 * 1. 核心实体保持轻量：功能通过 BirdModule / BirdModuleManager 注册与调度。
 * 2. 单一职责、低耦合：飞行、导航、侦察、摄像、动画、存储、升级各自独立。
 * 3. 服务端权威：实体状态、权限、物品与指令在服务端校验；客户端只负责表现。
 * 4. 持久化与同步分离：持久数据使用模块化 NBT；网络数据需单独定义并验证。
 * 5. 可选兼容：ARGlasses / Superb Warfare / Doggie's New Vehicle 不得成为核心硬依赖。
 * 6. 资源与逻辑分离：Blockbench 模型、材质、动画独立维护，不在业务类中硬编码。
 * 7. 安全降级：未安装兼容模组、缺少接口或模块失败时，不伪造功能执行结果。
 * 8. 保留已有功能和旧存档迁移；禁止未经验证声称编译或实机通过。
 *
 * 【整体架构（统一目标结构）】
 * 入口 ARReconBird / registry / config
 *   ↓
 * 核心 entity + BirdModule + BirdModuleManager + ModuleRegistry
 *   ├─ ownership：主人、实体身份与权限
 *   ├─ flight / navigation：飞行、避障、巡逻、返航
 *   ├─ camera / recon：真实摄像数据、侦察与目标记录
 *   ├─ projection：机械眼投影原点、姿态、数据输出
 *   ├─ storage / interaction / upgrade：存储、交互、升级
 *   ├─ client/model/renderer/animation：仅客户端模型与动画
 *   └─ api / network / config：跨模块接口、同步、配置
 *   ↓
 * compat（可选适配）：ARGlasses / Superb Warfare /
 * Doggie's New Vehicle / CustomHUD / PhoneCore
 *
 * 【跨模组边界】
 * AR Recon Bird：真实机械鸟实体、飞行、侦察、摄像状态、投影数据。
 * ARGlasses：全息 HUD、三维投影渲染、RTS 沙盒、弹道预测与指挥交互。
 * 载具与火炮：由对应模组执行真实操作；未验证接口时只能展示/模拟。
 *
 * 【模块生命周期】
 * 创建实体 → 注册模块 → 加载 NBT → 服务端 Tick → 保存 NBT → 卸载。
 * 客户端动画与渲染独立；网络指令必须经过服务端校验。
 * 以上为统一目标架构；目录或功能尚未实现不表示已经完成。
 *
 * 【本文件职责】
 * 职责：实体桥接层
 * 开发者修改指南：只保留 Minecraft 实体 API 与模块委托；新增功能优先放到独立模块。
 * 所属范围：entity；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.entity;

import dev.arglasses.reconbird.module.BirdModuleManager;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import dev.arglasses.reconbird.module.ModuleRegistry;
import dev.arglasses.reconbird.module.core.OwnershipModule;
import dev.arglasses.reconbird.module.core.OwnerIdentity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import dev.arglasses.reconbird.module.control.AutoTargetTracker;
import dev.arglasses.reconbird.module.control.RemoteFlightController;
import dev.arglasses.reconbird.module.control.BirdObservation;
import dev.arglasses.reconbird.module.control.BirdTelemetry;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import dev.arglasses.reconbird.module.navigation.OwnerFollowModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import dev.arglasses.reconbird.item.ReconBirdItem;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import dev.arglasses.reconbird.module.navigation.OwnerRecallModule;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.entity.player.Inventory;
import dev.arglasses.reconbird.module.storage.StorageModule;

/** 机械鸟实体桥接层，负责原版交互、模块持久化及客户端动画同步。 */
public class ReconBirdEntity extends PathfinderMob {
    /** 只同步动画所需状态，不同步模块管理器和完整 NBT。 */
    private static final EntityDataAccessor<Integer> FLIGHT_ANIMATION_STATE =
            SynchedEntityData.defineId(ReconBirdEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Optional<UUID>> OWNER_ID =
            SynchedEntityData.defineId(ReconBirdEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    // 正值为部署开始时刻，负值表示回收。只传一次服务器游戏刻，不传每帧骨骼。
    private static final EntityDataAccessor<Long> HINGES =
            SynchedEntityData.defineId(ReconBirdEntity.class, EntityDataSerializers.LONG);
    public void unfolding(){entityData.set(HINGES, Math.max(1L,level().getGameTime()));}
    public long hingeStamp(){return entityData.get(HINGES);}
    public float fold(float partial){
        long stamp=hingeStamp();
        if(stamp==0)return 0;
        float t=Math.clamp((level().getGameTime()-Math.abs(stamp)+partial)/16f,0,1);
        // 收翼先控速再锁定，展开时前半段快速打开，末段保留制动。
        t=stamp<0?t*t*(3-2*t):1-(1-t)*(1-t)*(1-t);
        return stamp<0?t:1-t;
    }
    private static final EntityDataAccessor<CompoundTag> TELEMETRY =
            SynchedEntityData.defineId(ReconBirdEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> PATROL_ROUTE =
            SynchedEntityData.defineId(ReconBirdEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private long syncedRouteRevision = -1;
    private long lastTelemetry = Long.MIN_VALUE;

    public int telemetryEnergy() { var tag=entityData.get(TELEMETRY); return tag.contains("Energy")?tag.getInt("Energy"):-1; }
    public int telemetryFlags() { return entityData.get(TELEMETRY).getInt("Flags"); }
    public net.minecraft.network.chat.Component activityLabel() {
        String activity = entityData.get(TELEMETRY).getString("Activity");
        return net.minecraft.network.chat.Component.translatable(activity.isEmpty()
                ? "map.arglasses.task." + telemetryTask().toLowerCase(java.util.Locale.ROOT)
                : "camera.arglasses.activity." + activity);
    }

    public dev.arglasses.reconbird.module.navigation.AutonomyModule.Settings autonomySettings() {
        var values = dev.arglasses.reconbird.module.navigation.AutonomyModule.Behavior.values();
        var tag = entityData.get(TELEMETRY);
        if (!tag.contains("Distance")) return dev.arglasses.reconbird.module.navigation.AutonomyModule.Settings.DEFAULT;
        return new dev.arglasses.reconbird.module.navigation.AutonomyModule.Settings(
                values[Math.clamp(tag.getInt("Behavior"),0,values.length-1)],
                values[Math.clamp(tag.getInt("Completed"),0,values.length-1)],
                tag.getBoolean("ReturnOnLoss"), tag.getInt("Distance"), tag.getInt("Radius"),
                tag.getInt("Altitude"), tag.getBoolean("Identify"));
    }

    public String telemetryTask() { return entityData.get(TELEMETRY).getString("Task"); }
    public int telemetryWaypointIndex() {
        CompoundTag tag = entityData.get(TELEMETRY);
        return tag.contains("Index") ? tag.getInt("Index") : -1;
    }
    public int telemetryWaypointCount() { return entityData.get(TELEMETRY).getInt("Count"); }
    public Optional<Vec3> telemetryWaypoint() {
        CompoundTag tag = entityData.get(TELEMETRY);
        return tag.contains("X") ? Optional.of(new Vec3(
                tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"))) : Optional.empty();
    }

    public List<Vec3> trackedPatrolRoute() {
        ListTag points = entityData.get(PATROL_ROUTE).getList("Points", Tag.TAG_COMPOUND);
        var route = new ArrayList<Vec3>(Math.min(points.size(), 16));
        for (int i = 0; i < Math.min(16, points.size()); i++) {
            CompoundTag point = points.getCompound(i);
            Vec3 position = new Vec3(point.getDouble("X"), point.getDouble("Y"), point.getDouble("Z"));
            if (Double.isFinite(position.x) && Double.isFinite(position.y) && Double.isFinite(position.z)) route.add(position);
        }
        return List.copyOf(route);
    }

    private void syncPatrolRoute() {
        var patrol = modules.require("patrol_return", PatrolReturnModule.class);
        long revision = patrol.routeRevision();
        if (syncedRouteRevision == revision) return;
        ListTag points = new ListTag();
        for (Vec3 position : patrol.waypoints()) {
            CompoundTag point = new CompoundTag();
            point.putDouble("X", position.x);
            point.putDouble("Y", position.y);
            point.putDouble("Z", position.z);
            points.add(point);
        }
        CompoundTag snapshot = new CompoundTag();
        if (!points.isEmpty()) snapshot.put("Points", points);
        entityData.set(PATROL_ROUTE, snapshot);
        syncedRouteRevision = revision;
    }

    private void syncTelemetry() {
        long now = level().getGameTime();
        if (lastTelemetry != Long.MIN_VALUE && now >= lastTelemetry && now - lastTelemetry < 5) return;
        if (lastTelemetry == Long.MIN_VALUE && Math.floorMod(now + getId(), 5) != 0) return;
        // Vanilla tracks dirty data and supplies current values on first tracking.
        entityData.set(TELEMETRY, BirdTelemetry.snapshot(this));
        lastTelemetry = now;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FLIGHT_ANIMATION_STATE, FlightState.GROUNDED.wireId());
        builder.define(OWNER_ID, Optional.empty());
        builder.define(HINGES,0L);
        builder.define(TELEMETRY, new CompoundTag());
        builder.define(PATROL_ROUTE, new CompoundTag());
    }

    /** 客户端只读的飞行阶段，异常网络数据回退为地面状态。 */
    public FlightState getVisualFlightState() {
        int index = entityData.get(FLIGHT_ANIMATION_STATE);
        return FlightState.fromWireId(index);
    }

    private void syncVisualFlightState() {
        FlightState next = modules.require("flight", FlightModule.class).state();
        if (entityData.get(FLIGHT_ANIMATION_STATE) != next.wireId())
            entityData.set(FLIGHT_ANIMATION_STATE, next.wireId());
    }

    private final BirdModuleManager modules;
    private final OwnershipModule ownership;
    private final RemoteFlightController remote = new RemoteFlightController();
    private final AutoTargetTracker targetTracker = new AutoTargetTracker();
    private final BirdObservation observation = new BirdObservation();

    public RemoteFlightController remoteController() { return remote; }
    public AutoTargetTracker targetTracker() { return targetTracker; }
    public BirdObservation observation() { return observation; }
    public ReconBirdEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        modules = ModuleRegistry.create(this);
        ownership = modules.require("ownership", OwnershipModule.class);
    }
    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes().add(Attributes.MAX_HEALTH, 20.0).add(Attributes.MOVEMENT_SPEED, 0.25);
    }
    /** 只读模块入口：第三方扩展可通过稳定 ID 查询已注册模块。 */
    public BirdModuleManager getBirdModules() { return modules; }

    public UUID getOwnerId() {
        return level().isClientSide() ? entityData.get(OWNER_ID).orElse(null) : ownership.ownerId();
    }

    public void setOwnerId(UUID id) {
        ownership.setOwnerId(id);
        if (!level().isClientSide() && id != null) setPersistenceRequired();
        syncOwner();
    }

    private void syncOwner() {
        if (!level().isClientSide()) entityData.set(OWNER_ID, Optional.ofNullable(ownership.ownerId()));
    }
    /** 肩部附着时保留交互命中盒，同时免除与玩家的相互推挤。 */
    @Override public boolean isPushable() {
        return getVisualFlightState() != FlightState.PERCHED && super.isPushable();
    }

    /** 停靠期间由肩部模块控制位置，暂停鸟主动推挤其他实体。 */
    @Override protected void pushEntities() {
        if (getVisualFlightState() != FlightState.PERCHED) {
            super.pushEntities();
        }
    }

    /** 已绑定的旧存档实体也不会因距离过远而自然消失。 */
    @Override public boolean requiresCustomPersistence() {
        return getOwnerId() != null || super.requiresCustomPersistence();
    }

    @Override public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return getOwnerId() == null && super.removeWhenFarAway(distanceToClosestPlayer);
    }

    /**
     * 玩家交互入口（服务端权威）。
     * 首次右键绑定主人；普通右键切换跟随；潜行空手回收，持物召回。
     * 投掷部署由物品实现，肩部附着由独立模块实现；客户端菜单尚未实现。
     */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide()) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer operator) || !operator.isAlive() || operator.isSpectator()
                || !isAlive() || isRemoved()) return InteractionResult.PASS;
        if (!BirdCommandService.online(operator)) return InteractionResult.PASS;
        UUID ownerId = getOwnerId();
        if (ownerId == null) {
            setOwnerId(operator.getUUID());
            getBirdModules().require("patrol_return", PatrolReturnModule.class).setHome(this);
            operator.displayClientMessage(Component.translatable("message.arreconbird.claimed"), true);
            return InteractionResult.CONSUME;
        }
        if (!OwnerIdentity.matches(ownerId, operator.getUUID())) {
            operator.displayClientMessage(Component.translatable("message.arreconbird.not_owner"), true);
            return InteractionResult.CONSUME;
        }
        if (!BirdCommandService.authorized(operator, this)) return InteractionResult.PASS;
        // 主人潜行空手右键：将实体打包为一个机械鸟物品。
        // 先检查背包空间，再生成物品；仅在成功入包后移除实体，避免丢失或复制。
        if (operator.isShiftKeyDown() && operator.getMainHandItem().isEmpty()) {
            recoverTo(operator);
            return InteractionResult.CONSUME;
        }
        // 主人手持箱子右键：打开机械鸟 27 格储物，避免与原有空手回收、召回及跟随冲突。
        if (!operator.isShiftKeyDown() && operator.getMainHandItem().is(Items.CHEST)) {
            StorageModule storage = modules.require("storage", StorageModule.class);
            operator.openMenu(new MenuProvider() {
                @Override public Component getDisplayName() {
                    return Component.translatable("container.arreconbird.storage");
                }
                @Override public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
                    return ChestMenu.threeRows(id, inventory, storage);
                }
            });
            return InteractionResult.CONSUME;
        }
        if (!BirdCommandService.controlAuthorized(operator,this)) {
            operator.displayClientMessage(Component.translatable("radial.arglasses.needs_visor"),true);
            return InteractionResult.CONSUME;
        }
        if (operator.isShiftKeyDown()) {
            boolean ok = BirdCommandService.recall(operator, this);
            operator.displayClientMessage(Component.translatable(ok
                ? "message.arreconbird.recalling" : "message.arreconbird.command_failed"), true);
        } else {
            OwnerFollowModule follow = getBirdModules().require("owner_follow", OwnerFollowModule.class);
            boolean enable = !follow.enabled();
            boolean ok = BirdCommandService.follow(operator, this, enable);
            operator.displayClientMessage(Component.translatable(!ok
                ? "message.arreconbird.command_failed"
                : enable ? "message.arreconbird.follow_on" : "message.arreconbird.follow_off"), true);
        }
        return InteractionResult.CONSUME;
    }

    /** 空手交互和转盘走同一原子回收路径，只有成功入包才移除同 UUID 实体。 */
    /** 开锁和入包时均校验回收空间。折叠过程中有人封墙时，不允许隔墙取回。 */
    private boolean pickupPath(ServerPlayer operator){
        if(operator.level()!=level()||operator.distanceToSqr(this)>16)return false;
        var delta=operator.getEyePosition().subtract(getBoundingBox().getCenter());
        int n=Math.max(1,(int)Math.ceil(delta.length()*10));
        for(int i=0;i<=n;i++){
            var box=getBoundingBox().deflate(.025).move(delta.scale((double)i/n));
            if(!level().noCollision(this,box))return false;
        }
        return true;
    }

    public boolean recoverTo(ServerPlayer operator) {
        if(isRemoved()||!isAlive()||operator.level()!=level()||!operator.isAlive())return false;
        if (!BirdCommandService.authorized(operator, this) || !pickupPath(operator)) return false;
        if (operator.getInventory().getFreeSlot() < 0) {
            operator.displayClientMessage(Component.translatable("message.arreconbird.inventory_full"), true);
            return false;
        }
        if(hingeStamp()<0)return false;
        RemoteFlightController.stop(this);
        entityData.set(HINGES,-Math.max(1L,level().getGameTime()));
        return true;
    }

    /** 在收翼完成时再次校验。未提交的动作不落盘，中断后保留原实体，不预先复制物品。 */
    private boolean commitFold(){
        var operator=BirdCommandService.loadedOwner(this);
        if(operator==null||!operator.isAlive()||!BirdCommandService.authorized(operator,this)
                ||!pickupPath(operator)||operator.getInventory().getFreeSlot()<0)return false;
        ItemStack packed = ReconBirdItem.pack(this);
        if (!operator.getInventory().add(packed) || !packed.isEmpty()) return false;
        modules.require("shoulder_perch", ShoulderPerchModule.class).detach(this);
        dev.arglasses.core.persistence.DeviceDirectory.of(operator.server).recovered(getUUID());
        discard();
        operator.displayClientMessage(Component.translatable("message.arreconbird.packed"), true);
        return true;
    }

    private long audibleStamp;
    private Long nameSeed;

    /** 名称种子随实体保存。所有权与身份仍由 UUID 字段确定。 */
    public void setNameSeed(Long seed) { nameSeed = seed; }

    public Long nameSeed() { return nameSeed; }

    /** 模块持久数据在物品和实体之间完整往返；旧 Owner 键继续兼容。 */
    public CompoundTag saveToItem() {
        CompoundTag tag = new CompoundTag();
        CompoundTag data = new CompoundTag();
        modules.save(data);
        CompoundTag storageData = data.getCompound("storage");
        modules.require("storage", StorageModule.class).saveItems(storageData, registryAccess());
        data.put("storage", storageData);
        tag.put("BirdModules", data);
        if (getOwnerId() != null) tag.putUUID("Owner", getOwnerId());
        tag.putFloat("Health", getHealth());
        return tag;
    }
    public void loadFromItem(CompoundTag tag) {
        if (tag.contains("BirdModules", 10)) {
            CompoundTag data = tag.getCompound("BirdModules");
            modules.load(data);
            if (data.contains("storage", 10)) modules.require("storage", StorageModule.class)
                    .loadItems(data.getCompound("storage"), registryAccess());
        }
        if (getOwnerId() == null && tag.hasUUID("Owner")) setOwnerId(tag.getUUID("Owner"));
        syncOwner();
        modules.require("shoulder_perch", ShoulderPerchModule.class).clearStoredAttachment();
        validateRestoredFlight();
        float health = tag.getFloat("Health");
        if (Float.isFinite(health) && health > 0) setHealth(Math.min(health, getMaxHealth()));
    }

    private boolean waitingForOwner;
    public boolean waitingForOwner() { return waitingForOwner; }

    @Override public void tick() {
        if (!level().isClientSide() && isAlive() && !isRemoved()) {
            if (modules.require("shoulder_perch", ShoulderPerchModule.class).awaitingOwner()) {
                setNoGravity(true);
                setDeltaMovement(Vec3.ZERO);
            }
            if (nameSeed == null) nameSeed = random.nextLong();
            if (tickCount % 20 == 0 && level() instanceof net.minecraft.server.level.ServerLevel serverLevel)
                dev.arglasses.core.persistence.DeviceDirectory.of(serverLevel.getServer()).locate(this);
            // Invalidate owner-dependent movement before vanilla applies last tick's velocity.
            var navigation = modules.require("navigation", NavigationModule.class);
            var owner = BirdCommandService.loadedOwner(this);
            boolean offline = getOwnerId() != null && !BirdCommandService.availableOwner(owner, this);
            if (offline && !waitingForOwner) suspendOwnerControl();
            else if (!offline && waitingForOwner) navigation.resetSteering();
            waitingForOwner = offline;
            if (!waitingForOwner && !RemoteFlightController.active(this) && navigation.hasTarget()
                    && modules.require("flight", FlightModule.class).state() == FlightState.HOVERING)
                modules.require("flight", FlightModule.class).requestState(FlightState.FLYING);
            observation.tick(this);
            if (!waitingForOwner && !RemoteFlightController.active(this)) navigation.validateTarget(this);
            AutoTargetTracker.tick(this);
        }
        if (!level().isClientSide() && isAlive() && isNoGravity() && getDeltaMovement().lengthSqr() > 0
                && !NavigationModule.canApplyVelocity(this, getDeltaMovement())) {
            setDeltaMovement(Vec3.ZERO);
        }
        super.tick();
        if(level().isClientSide()&&hingeStamp()!=0&&hingeStamp()!=audibleStamp){
            audibleStamp=hingeStamp();
            long delta=level().getGameTime()-Math.abs(audibleStamp);
            if(delta>=0&&delta<12)level().playLocalSound(getX(),getY(),getZ(),
                    net.minecraft.sounds.SoundEvent.createVariableRangeEvent(dev.arglasses.ARGlasses.id(
                        audibleStamp<0?"optic.stow":"optic.deploy")),net.minecraft.sounds.SoundSource.PLAYERS,
                    dev.arglasses.arsenal.ArsenalConfig.OPTIC_VOLUME.get().floatValue(),1f,false);
        }
        if (!level().isClientSide() && isAlive() && !isRemoved()) {
            modules.serverTick();
            if(hingeStamp()<0){
                setDeltaMovement(Vec3.ZERO);
                if(level().getGameTime()+hingeStamp()>=16){
                    entityData.set(HINGES,0L);
                    if(commitFold())return;
                    unfolding();
                }
            }else RemoteFlightController.apply(this);
            syncVisualFlightState();
            syncPatrolRoute();
            syncTelemetry();
        }
    }
    public void suspendOwnerControl() { suspendOwnerControl(false); }

    public void suspendOwnerControl(boolean loggingOut) {
        var navigation = modules.require("navigation", NavigationModule.class);
        waitingForOwner = true;
        observation.clear(this);
        RemoteFlightController.stop(this);
        if(modules.require("owner_recall", OwnerRecallModule.class).active())navigation.clearTarget();
        var shoulder = modules.require("shoulder_perch", ShoulderPerchModule.class);
        if (loggingOut) shoulder.suspendForLogout(this);
        else shoulder.detach(this);
        navigation.resetSteering();
        setDeltaMovement(Vec3.ZERO);
        var flight = modules.require("flight", FlightModule.class);
        if (flight.state() == FlightState.FLYING || flight.state() == FlightState.GLIDING)
            flight.requestState(FlightState.HOVERING);
    }

    private void clearControlSessions() {
        observation.clear(this);
        RemoteFlightController.stop(this);
        AutoTargetTracker.stop(this);
    }

    @Override public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide() && !isAlive()) {
            clearControlSessions();
            modules.require("owner_recall", OwnerRecallModule.class).cancel(this);
            modules.require("patrol_return", PatrolReturnModule.class).stop(this);
        }
    }

    @Override public void onRemovedFromLevel() {
        if (!level().isClientSide()) clearControlSessions();
        super.onRemovedFromLevel();
    }

    private void validateRestoredFlight() {
        if (level().isClientSide()) return;
        var navigation = modules.require("navigation", NavigationModule.class);
        navigation.validateTarget(this);
        modules.require("patrol_return", PatrolReturnModule.class).validateDimension(this);
        FlightModule flight = modules.require("flight", FlightModule.class);
        if (!navigation.hasTarget() && (flight.state() == FlightState.FLYING || flight.state() == FlightState.GLIDING)) {
            flight.requestState(FlightState.HOVERING);
            setDeltaMovement(Vec3.ZERO);
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (nameSeed != null) tag.putLong("DeviceNameSeed", nameSeed);
        CompoundTag data = new CompoundTag();
        modules.save(data);
        CompoundTag storageData = data.getCompound("storage");
        modules.require("storage", StorageModule.class).saveItems(storageData, registryAccess());
        data.put("storage", storageData);
        tag.put("BirdModules", data);
        var tracking = targetTracker.save();
        if (!tracking.isEmpty()) tag.put("BirdTracking", tracking);
        // Legacy key for backwards compatibility with v0.9.
        if (getOwnerId() != null) tag.putUUID("Owner", getOwnerId());
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        nameSeed = tag.contains("DeviceNameSeed", net.minecraft.nbt.Tag.TAG_LONG) ? tag.getLong("DeviceNameSeed") : null;
        if (!level().isClientSide()) {
            clearControlSessions();
            targetTracker.load(tag.getCompound("BirdTracking"));
        }
        if (tag.contains("BirdModules", 10)) {
            CompoundTag data = tag.getCompound("BirdModules");
            modules.load(data);
            if (data.contains("storage", 10)) modules.require("storage", StorageModule.class)
                    .loadItems(data.getCompound("storage"), registryAccess());
        }
        // 兼容旧存档：仅当新模块没有主人信息时，才回退读取旧 Owner 键。
        if (getOwnerId() == null && tag.hasUUID("Owner")) setOwnerId(tag.getUUID("Owner"));
        if (!level().isClientSide()) {
            syncOwner();
            if (getOwnerId() != null) setPersistenceRequired();
            validateRestoredFlight();
            syncVisualFlightState();
            lastTelemetry = Long.MIN_VALUE;
            boolean restoringPerch = modules.require("shoulder_perch", ShoulderPerchModule.class).awaitingOwner();
            if (restoringPerch) {
                setNoGravity(true);
                setDeltaMovement(Vec3.ZERO);
            } else if (getVisualFlightState() == FlightState.GROUNDED) setNoGravity(false);
        }
    }
}
