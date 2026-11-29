/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/registry/BirdEntities.java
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
 * 职责：基础注册或客户端支持
 * 开发者修改指南：保持单一职责；新增逻辑优先在所属模块扩展。
 * 所属范围：registry；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.registry;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

/** 机械鸟实体类型注册，沿用原有注册 ID 以兼容存档。 */
public final class BirdEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, ARReconBird.MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<ReconBirdEntity>> RECON_BIRD =
        ENTITIES.register("recon_bird", id ->
                EntityType.Builder.<ReconBirdEntity>of(ReconBirdEntity::new, MobCategory.CREATURE)
                        .sized(0.65f, 0.8f).clientTrackingRange(8).updateInterval(3).build(id.toString()));
    private BirdEntities() {}
}
