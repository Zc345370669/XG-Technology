/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/module/BirdModuleManager.java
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
 * 职责：模块实例调度与 NBT 管理
 * 开发者修改指南：注册顺序即 Tick 顺序；不得在这里写飞行、摄像等具体业务逻辑。
 * 所属范围：module；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.module;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.nbt.CompoundTag;
import java.util.Collection;
import java.util.Objects;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每只机械鸟独立拥有的模块容器。
 * <p>修改注册、调度、保存策略请在此类进行；具体玩法逻辑不要写入此类。
 * <p>注意：当前版本未实现异常隔离或模块依赖排序，不要假定其已具备这些能力。
 */
public final class BirdModuleManager {
    private final Map<String, BirdModule> modules = new LinkedHashMap<>();
    private final ReconBirdEntity owner;
    private CompoundTag unloadedData = new CompoundTag();
    public BirdModuleManager(ReconBirdEntity owner) { this.owner = owner; }
    /** 注册独立模块；初始化失败时撤销注册，避免留下半初始化模块。 */
    public void register(BirdModule module) {
        Objects.requireNonNull(module, "module");
        String id = Objects.requireNonNull(module.id(), "module id");
        if (id.isBlank()) throw new IllegalArgumentException("Module id must not be blank");
        if (modules.containsKey(id)) throw new IllegalArgumentException("Duplicate module: " + id);
        modules.put(id, module);
        try {
            module.onAttach(owner);
        } catch (RuntimeException | Error ex) {
            modules.remove(id);
            throw ex;
        }
    }

    /** 根据稳定 ID 获取模块；不存在时返回 null，供可选模块安全降级。 */
    public BirdModule get(String id) { return modules.get(id); }

    /** 根据 ID 和类型获取模块；类型不符时明确报错，避免隐藏的强制转换错误。 */
    public <T extends BirdModule> T require(String id, Class<T> type) {
        BirdModule module = modules.get(id);
        if (!type.isInstance(module)) {
            throw new IllegalStateException("Required module missing or wrong type: " + id);
        }
        return type.cast(module);
    }

    public Collection<BirdModule> all() { return java.util.Collections.unmodifiableCollection(modules.values()); }
    private static final java.util.Set<String> AUTONOMOUS_FLIGHT = java.util.Set.of(
            "navigation", "owner_follow", "patrol_return", "owner_recall", "orbit", "autonomy");

    /** 暂停产生航向的模块，飞行安全、电量和侦察继续处理。 */
    public void serverTick() {
        boolean manual = dev.arglasses.reconbird.module.control.RemoteFlightController.active(owner);
        for (BirdModule module : modules.values()) {
            if (!manual || !AUTONOMOUS_FLIGHT.contains(module.id())) module.serverTick(owner);
        }
    }
    public void save(CompoundTag root) {
        for (String key : unloadedData.getAllKeys()) {
            var tag = unloadedData.get(key);
            if (!modules.containsKey(key) && tag != null) root.put(key, tag.copy());
        }
        for (BirdModule module : modules.values()) {
            CompoundTag data = new CompoundTag();
            module.save(data);
            root.put(module.id(), data);
        }
    }
    public void load(CompoundTag root) {
        unloadedData = root.copy();
        for (BirdModule module : modules.values()) {
            if (root.contains(module.id(), 10)) module.load(root.getCompound(module.id()));
            unloadedData.remove(module.id());
        }
    }
    public void detach() { for (BirdModule module : modules.values()) module.onDetach(owner); }
}
