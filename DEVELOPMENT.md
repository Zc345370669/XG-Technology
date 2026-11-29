# 开发指南

安装 JDK 21。工程使用 Gradle Wrapper 8.14.3、NeoGradle 7.1.38 和 NeoForge 21.1.235。首次构建需要下载 Gradle、NeoForge、Minecraft 映射及素材。Linux 或 macOS 在项目根目录执行：

```sh
./gradlew clean build
./gradlew runClient
./gradlew runServer
```

Windows 使用 `gradlew.bat`。输出位于 `build/libs`。单元回归随 `check` 执行。默认运行目录是 `runs/client` 和 `runs/server`；调试服务器时使用测试世界。配置文件 `arglasses-client.toml` 保存摄像头画质和最小化状态，眼镜布局继续由原版布局设置文件管理。

从 `ARGlassesMod` 查找注册，从 `CoreNetwork` 查找包处理器，从 `ClientEvents` 查找眼镜帧处理，从 `ReconWindow` 查找客户端观察会话。机械鸟主体入口是 `ReconBirdEntity` 和 `ModuleRegistry`。新增第三方适配参见 [COMPATIBILITY.md](COMPATIBILITY.md)。


## 第 28 阶段的回归入口

运行 `./gradlew checkStageTwentyEight` 可单独检查弹药弹簧、连续射击、三种十位跨越、换弹中断、上方机械鸟倾斜后的中心和反投影、组合冲击及环境参数回退。完整 `./gradlew clean build` 同时运行原有设备、布局、导航、扫描锁定、弹道与网络测试。测试报告给出 NeoForge 正式启动环境所用的依赖版本、人工输入和实际日志。

新增物理源时，先提交与宿主姿态一致的世界空间发射点和方向，再确认相同弹种在目标环境的每刻更新顺序。原生物理查询只能在游戏线程读取。提供器异常或数据失效时清除精确标记。延迟或稳定器强度只传入投影。保持世界碰撞和交互命中由其自身的实际坐标决定。

## 卓越前线 HUD 回归

运行 `./gradlew checkSuperbHud` 检查供弹读数、风险色、右侧面板朝向和投影命中。客户端用 `-Darglasses.camera.debugPose=true` 记录机械鸟镜头与主镜头角度。测试时让机械鸟和载具分别面向不同标记，再从步行状态切换到座舱，观察同一个机械鸟小窗。正式客户端用发布版卓越前线及其依赖；专用服可使用同一模组组合验证启动和多人同步。

## v0.20.4 本地开发

使用完整 JDK 21 安装包，设置 `JAVA_HOME` 后执行：

```sh
./gradlew --version
./gradlew clean compileJava processResources test build
./gradlew runClient
./gradlew runServer
```

构建会运行 `checkWeaponAndCamera`，覆盖 100 刻度、小数刻度、真实状态断开后的清理、满蓄力冲击波、备弹淡出、画幅裁切和低频避让。客户端中装备 AR 眼镜，按 H 可在布局编辑器选择对应模块，Ctrl+M 打开独立参数页。开关、空间变换、颜色和惯性使用原布局序列化，组件参数使用 `config/arglasses-client.toml`。

兼容扩展从 `WeaponEffectSources` 和 `HudReservations` 注册只读客户端数据。应提供明确的武器、炮位与蓄力周期证据。世界、客户端 main 线程、画布逻辑像素和离屏机械鸟的归一化坐标各自独立。避免从武器名称、按键状态或模组是否安装倒推能力。诊断只列出注册表 ID、已安装版本、适配来源及失败状态。可选开发日志开关为 `-Darglasses.weaponEffects.debug=true` 与 `-Darglasses.camera.debugPose=true`。

## 第 31 阶段验证入口

`./gradlew clean build --stacktrace` 会运行原有 JavaExec 回归和 `checkAdaptiveOptics`；`./gradlew test --stacktrace` 是原 Gradle 测试入口。项目的专项检查由 `check` 发起。工作台验证使用同一 release JAR，在无作弊的单人存档检验 2×2 拒绝和 3×3 成功。

新增第三方镜片时，用 `OpticHud.register` 协商分类。请先确认当前视角来自宿主真实的渲染或视口 API；可视区域使用归一化 GUI 坐标。可用 `-Darglasses.optic.debug=true` 检查实际切换。新增配方请保留命名空间，检查独立配方 ID 和实际材料重叠。
