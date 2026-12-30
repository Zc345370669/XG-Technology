/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/module/ModuleRegistry.java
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
 * 职责：模块统一装配入口
 * 开发者修改指南：新增服务端功能模块时，在 create() 中注册；不要把业务实现放进本类。
 * 所属范围：module；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.module;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.core.OwnershipModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.navigation.OwnerFollowModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import dev.arglasses.reconbird.module.navigation.OwnerRecallModule;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import dev.arglasses.reconbird.module.storage.StorageModule;
import dev.arglasses.reconbird.module.recon.ReconCameraModule;

/**
 * 统一模块注册表。新增模块请在 create() 中显式注册，便于代码审查。
 * <p>可选模组适配需要独立检测，不允许直接引用未安装模组的运行时类。
 */
public final class ModuleRegistry {
    private ModuleRegistry() {}
    public static BirdModuleManager create(ReconBirdEntity entity) {
        BirdModuleManager manager = new BirdModuleManager(entity);
        manager.register(new OwnershipModule());
        manager.register(new NavigationModule());
        manager.register(new FlightModule());
        // 跟随模块放在飞行模块后：本 Tick 生成目标，下 Tick 开始运动。
        manager.register(new OwnerFollowModule());
        manager.register(new PatrolReturnModule());
        manager.register(new OwnerRecallModule());
        manager.register(new dev.arglasses.reconbird.module.navigation.OrbitModule());
        manager.register(new dev.arglasses.reconbird.module.navigation.AutonomyModule());
        manager.register(new ShoulderPerchModule());
        manager.register(new StorageModule());
        manager.register(new dev.arglasses.reconbird.module.power.EnergyModule());
        manager.register(new ReconCameraModule());
        return manager;
    }
}
