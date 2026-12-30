/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/module/flight/FlightModule.java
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
 * 职责：飞行功能扩展点
 * 开发者修改指南：负责状态切换、服务端更新与 NBT；已实现基础速度控制、目标导航和局部射线避障；尚未实现全局寻路和目标跟随。
 * 所属范围：module；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.module.flight;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import net.minecraft.nbt.CompoundTag;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import net.minecraft.world.phys.Vec3;

/**
 * 飞行模块：服务端驱动状态机和基础速度控制，不使用传送移动实体。
 * 第三方调用 requestState() 前必须由上层验证主人权限和操作条件。
 */
public final class FlightModule implements BirdModule {
    private final FlightStateMachine machine = new FlightStateMachine();
    private final FlightMotionController motion = new FlightMotionController();
    private static final int THROW_TICKS = 7;
    private int throwTicks;

    /** 部署时重置瞬时飞行阶段，随后由原版重力和碰撞处理初始抛物运动。 */
    public void beginDeployment(ReconBirdEntity bird, Vec3 velocity) {
        if (bird.level().isClientSide()) return;
        machine.restore(FlightState.GROUNDED.name(), 0);
        machine.transition(FlightState.TAKING_OFF);
        throwTicks = THROW_TICKS;
        bird.setNoGravity(false);
        bird.setDeltaMovement(velocity);
        bird.hasImpulse = true;
    }

    /** 只由停肩模块在重新验证主人的肩位后调用。 */
    public void restoreAttachment() { machine.restoreAttachment(); }

    @Override public String id() { return "flight"; }
    public FlightState state() { return machine.state(); }
    public int ticksInState() { return machine.ticksInState(); }

    /** 服务端目标指令入口；调用前由命令层验证玩家对鸟的控制权限。 */
    public boolean flyTo(ReconBirdEntity bird, Vec3 destination) {
        if (bird.level().isClientSide() || bird.getBirdModules().require("energy",
                dev.arglasses.reconbird.module.power.EnergyModule.class).empty()) return false;
        // 从肩部重新起飞前必须解除位置约束，避免飞行控制器与附着控制器争夺位置。
        NavigationModule navigation = bird.getBirdModules().require("navigation", NavigationModule.class);
        if (!navigation.setTarget(bird, destination)) return false;
        ShoulderPerchModule perch = bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class);
        if (perch.isPerched()) perch.detach(bird);
        if (machine.state() == FlightState.GROUNDED || machine.state() == FlightState.PERCHED
                || machine.state() == FlightState.LANDING) {
            if (!machine.transition(FlightState.TAKING_OFF)) {
                navigation.clearTarget();
                return false;
            }
            return true;
        }
        if (machine.state() == FlightState.HOVERING || machine.state() == FlightState.GLIDING) {
            machine.transition(FlightState.FLYING);
        }
        boolean accepted = machine.state() == FlightState.FLYING || machine.state() == FlightState.TAKING_OFF;
        if (!accepted) navigation.clearTarget();
        return accepted;
    }

    /** 状态请求只负责合法性检查；实际运动由独立 FlightMotionController 执行。 */
    public boolean requestState(FlightState next) { return machine.transition(next); }

    /**
     * 服务端驱动：先推进状态，再执行速度控制。
     * 起飞需要真实离地才切换到飞行；落地后恢复原版重力。
     */
    @Override public void serverTick(ReconBirdEntity bird) {
        if (bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class).awaitingOwner()) return;
        machine.tick();
        if (throwTicks > 0 && --throwTicks > 0) return;
        FlightState state = machine.state();
        if (state == FlightState.PERCHED) return;
        if (state == FlightState.TAKING_OFF && !bird.onGround() && machine.ticksInState() >= 4) {
            machine.transition(FlightState.FLYING);
        } else if (state == FlightState.TAKING_OFF && machine.ticksInState() >= 40) {
            machine.transition(FlightState.LANDING);
        } else if (state == FlightState.LANDING && bird.onGround()) {
            machine.transition(FlightState.GROUNDED);
        } else if ((state == FlightState.FLYING || state == FlightState.GLIDING || state == FlightState.HOVERING)
                && bird.onGround()) {
            // 遇到地面时先进入降落流程，避免长时间穿地或悬停贴地。
            machine.transition(FlightState.LANDING);
        }
        // 到达目标后进入悬停；导航模块先于飞行模块 Tick。
        NavigationModule navigation = bird.getBirdModules().require("navigation", NavigationModule.class);
        if (!navigation.hasTarget() && machine.state() == FlightState.FLYING
                && !dev.arglasses.reconbird.module.control.RemoteFlightController.active(bird)) {
            machine.transition(FlightState.HOVERING);
        }
        motion.update(bird, machine.state());
    }

    @Override public void save(CompoundTag tag) {
        tag.putString("State", machine.state().name());
        tag.putInt("TicksInState", machine.ticksInState());
        tag.putInt("ThrowTicks", throwTicks);
        tag.putInt("Schema", 2);
    }

    @Override public void load(CompoundTag tag) {
        machine.restore(tag.getString("State"), tag.getInt("TicksInState"));
        throwTicks = machine.state() == FlightState.TAKING_OFF
                ? Math.clamp(tag.getInt("ThrowTicks"), 0, THROW_TICKS) : 0;
    }
}
