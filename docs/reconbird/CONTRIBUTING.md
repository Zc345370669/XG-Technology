# AR Recon Bird 中文开发与贡献指南

## 从哪里开始修改

| 想修改什么 | 首选位置 | 注意事项 |
|---|---|---|
| 模块接口和生命周期 | `module/BirdModule.java` | 旧模块 ID 不得随意更名 |
| 注册新模块 | `module/ModuleRegistry.java` | 每只鸟独立实例 |
| 飞行逻辑 | `module/flight/FlightModule.java` | 目前仅为占位扩展点 |
| 主人绑定 | `module/core/OwnershipModule.java` | 保持旧版 Owner NBT 兼容 |
| 实体与游戏事件 | `entity/ReconBirdEntity.java` | 不堆积玩法逻辑 |
| 翅膀与姿态动画 | `client/BirdAnimationController.java` | 客户端表现，不改变服务端状态 |
| 模型骨骼 | `client/ReconBirdModel.java` | 与 Blockbench 骨骼命名保持一致 |
| 纹理/模型原件 | `assets/blockbench/` | 不覆盖可编辑原件 |

## 修改步骤

1. 阅读 `ARCHITECTURE.md` 和目标 Java 文件顶部中文说明。
2. 判断代码运行端：玩法和权限由服务端负责，渲染由客户端负责。
3. 新功能优先新增独立模块，实现 `BirdModule`，在 `ModuleRegistry` 注册。
4. 如果修改模块 ID 或 NBT 键，写出明确迁移逻辑；不要直接删除旧键支持。
5. 新增类使用英文标识符、中文 JavaDoc；重要方法写清参数、线程/运行端、返回值和副作用。
6. 修改后执行编译和 Minecraft 测试，记录实际执行的命令与结果。

## 当前尚未实现

自动飞行、摄像机、侦察、投影、27 格存储、升级、网络协议、跨模组运行时适配均不能因文档中出现就视为完成。当前无可验证的 Gradle 构建结果。

## 常见错误

- 不要把 ARGlasses 的 HUD/RTS 渲染直接复制进机械鸟核心。
- 不要在客户端动画中处理服务器背包或权限。
- 不要让可选模组成为类加载时的硬依赖。
- 不要在每刻进行昂贵的全世界实体扫描。
- 不要把开发文档或静态检查当成实机测试。
