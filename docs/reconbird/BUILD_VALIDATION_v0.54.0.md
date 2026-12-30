# AR Recon Bird v0.54.0-alpha 构建验证记录

基线：ARReconBird_v0.53.0-alpha_Complete_Package.zip。

## 已修改
- 修正 build.gradle 中遗留的 `version = '0.32.0-alpha'` 为 `0.54.0-alpha`。资源描述文件通过 `${modVersion}` 自动使用此值。

## 已执行
- Java 21 运行环境确认。
- 尝试 `./gradlew compileJava --offline --no-daemon --console=plain`：失败于 Gradle Wrapper 下载 Gradle 8.14.3，网络无法解析 services.gradle.org。**没有进入 NeoForge Java 编译**。
- 使用 `javac --release 21` 独立编译 4 个纯 Java 逻辑类和 7 个回归测试。
- 使用 `java` 分别运行 7 个测试：FlightRestoreTest、FlightStateWireIdTest、ShoulderPerchStateTest、FlightStateMachineTest、FlightTransitionMatrixTest（49 状态对）、StuckRecoveryTest、OwnerIdentityTest，全部 PASS。

## 未验证
- NeoForge 21.1.235 API 兼容性、全部 Java 源码编译、资源加载、客户端 GUI、服务端巡航/避障、真实 Minecraft 1.21.1 游戏运行。
- 没有生成新的模组 JAR。

## 后续
在具有 Gradle 8.14.3 分发包及 NeoForge 依赖缓存的环境执行 `./gradlew clean check build --no-daemon`，解决具体编译错误后开展单人和服务端实机测试。
