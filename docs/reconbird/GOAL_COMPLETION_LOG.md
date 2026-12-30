# 开发目标完成记录

完成后记录：目标编号、涉及源码、测试命令、测试结果、日期。未经验证不得填写已完成。

## G01

- 第 23 阶段于 2026-11-25（智利当地时间）完成构建验证。
- 经验证的目标为 Minecraft 1.21.1、NeoForge 21.1.235、OpenJDK 21.0.13.1、Gradle 8.14.3 与 NeoGradle 7.1.38。
- 涉及 Wrapper、Gradle 配置、模组元数据、实体注册和实体 NBT 生命周期方法。
- `./gradlew --version` 与 `./gradlew --console=plain --no-daemon --max-workers=3 --stacktrace clean build` 均通过。完整联网构建及停靠修复后的离线 `clean build` 均记录 `BUILD SUCCESSFUL`，产物为 `arreconbird-0.23.0-alpha.jar`。
- 其余目标按各自实机与功能验收范围继续保留。


## G25 — 构建、回归与资源检查

2026-11-26（智利当地时间）。执行 Gradle Wrapper 的 `clean build`，版本为 Minecraft 1.21.1、NeoForge 21.1.235、NeoGradle 7.1.38、Gradle 8.14.3、Java 21。客户端启动发现图标图集路径问题，修复后再次完整构建成功。产物为 `arreconbird-0.25.0-alpha.jar`。

- `build.gradle`、`tests/`、`ModulePersistenceTest.java` 在 `check` 中执行 8 个回归程序。独立 `javac --release 21` 也执行 7 项无 Minecraft 依赖回归。
- `tools/verify_resources.py` 通过 8 个 JSON、PNG、模型骨骼、动画引用、UV 范围和客户端注册隔离检查。
- 专用服务端实际验证机械鸟、物品与刷怪蛋注册，并用保存和重启后的世界验证旧 Owner 键、肩部重置、重力和未知模块字段。修改代码位于 `entity/`、`item/` 和 `module/`。
- 客户端进入单人世界。两端客户端同时连接本地专用服务端。服务端真实交互入口通过部署、异主拒绝、空手回收、重复调用保护以及带状态再部署回归。双客户端鼠标输入另验证完整的投掷、回收和再部署链路。
- 当前记录的覆盖范围以 `TEST_REPORT.md` 为准。未完成的玩法和全量实机验收保留在 `DEVELOPMENT_GOALS.md`。
