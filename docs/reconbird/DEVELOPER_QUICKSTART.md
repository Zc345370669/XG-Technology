# 开发者快速上手

1. 先阅读 `ARCHITECTURE.md`，了解已实现与目标架构的区别。
2. 实体入口：`entity/ReconBirdEntity.java`；不要直接在实体类堆叠玩法。
3. 模块接口：`module/BirdModule.java`，每个实体必须创建独立模块实例。
4. 注册位置：`module/ModuleRegistry.java`，模块 ID 必须唯一且保持稳定。
5. 模块管理：`module/BirdModuleManager.java`，使用 `require("ownership", OwnershipModule.class)` 获取必要模块；可选模块用 `get(id)` 检查是否存在。
6. NBT：每个模块只保存自己的子键，修改键名时必须考虑旧存档迁移。
7. 客户端渲染与服务端逻辑分离；跨模组调用必须先检查可选依赖是否存在。
8. 改动后运行 Gradle 编译和游戏内回归测试；当前交付包未完成上述测试。

## 注意
`getBirdModules()` 返回的是管理器本身，不是不可变视图。第三方代码不应在运行期间任意注册模块；新模块应通过 `ModuleRegistry.create()` 注册。
