# AR Recon Bird 统一整体架构（中文）v0.10.2

> 本文档同时对应所有 Java 文件顶部的中文整体架构注释。以下为目标架构，不代表全部功能已经实现。

## 1. 架构总图

```text
ARReconBird（入口 / 注册 / 配置）
  └─ ReconBirdEntity（轻量实体，持有 BirdModuleManager）
      └─ BirdModuleManager（注册 / 服务端 Tick / NBT / 卸载）
          ├─ OwnershipModule（主人与权限）[已有基础]
          ├─ FlightModule（飞行）[占位，AI 待开发]
          ├─ NavigationModule（导航、避障、返航）[待开发]
          ├─ CameraModule（机械眼摄像数据）[待开发]
          ├─ ReconModule（真实世界侦察）[待开发]
          ├─ ProjectionModule（投影原点、姿态、状态）[待开发]
          ├─ StorageModule（27 格存储）[待开发]
          ├─ InteractionModule（投掷、肩膀、召回）[待开发]
          └─ UpgradeModule（升级）[待开发]
  ├─ client（模型 / 渲染 / 动画）[已有基础]
  ├─ api / network / config（接口 / 同步 / 配置）[待完善]
  └─ compat（可选适配层）[待开发]
      ├─ ARGlasses（全息渲染与 RTS 指挥）
      ├─ Superb Warfare / Doggie's New Vehicle（载具相关数据适配）
      └─ CustomHUD / PhoneCore（显示与交互兼容）
```

## 2. 核心规则

1. 每个功能模块单一职责；模块通过稳定接口或事件通信，禁止循环依赖。
2. `ReconBirdEntity` 保持轻量；统一通过 `BirdModuleManager` 调度。
3. 服务器权威管理实体、权限、物品、移动与指令；客户端只渲染和处理交互输入。
4. NBT 存档按稳定模块 ID 分区，保留旧版 `Owner` 数据迁移。
5. 网络包需校验玩家权限、维度、实体身份、数据范围与速率。
6. 可选模组不存在或接口不兼容时安全降级，不伪造遥控或命中结果。
7. AR Recon Bird 与 ARGlasses 是两个独立 JAR；鸟提供真实数据，眼镜负责全息显示、3D RTS 沙盒及弹道预测。
8. 沙盒只显示真实存在且可侦察的实体；不凭空创造载具、生物、弹药。
9. 固定火炮自动火控不得突破原武器射程、炮管角度和弹药限制。
10. 模型、UV、动画与 Java 业务代码分离；每阶段必须明确编译和实机验证状态。

## 3. 当前实际状态

- 已有：入口、实体基础、生成物品、客户端模型基础、程序化动画基础、模块接口与管理器、主人模块、飞行模块边界。
- 待实现/验证：真实飞行 AI、导航、侦察、摄像、投影、存储、升级、网络、兼容适配、RTS 联动。
- 本次仅更新源码顶部中文注释和架构文档，不改变 Java 业务逻辑；未执行 Gradle 编译或 Minecraft 实机测试。
