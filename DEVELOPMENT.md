# CP10 · v0.22.1-survey-alpha

本次离线构建复用已缓存的 NeoForm 和第三方编译 API，交付不含本机缓存或验收驱动。tools/bench_glyphs.py 生成的局部中文字库也覆盖导航和紧急脱困提示。更新字库时使用 Noto Sans CJK Regular 合集的简中字体。

使用 Java 21、Gradle Wrapper 8.14.3、NeoGradle 7.1.38、NeoForge 21.1.235 与 Minecraft 1.21.1。根目录执行 ./gradlew build，Windows 用 gradlew.bat build。在 build/libs 选择模组本体。离线验证采用本地缓存，首次联网请保留仓库声明。测试驱动不属于模组。

[本次验收记录](CP10.md)

---

## 以下为历史记录，保留原版次含义

## 第 42 阶段 CP7 · 内部验收

Java 21，Gradle Wrapper 8.14.3，NeoGradle 7.1.38。先执行 `./gradlew build`，可选执行 `./gradlew runGameTestServer -PxgGameTestNamespaces=arglasses_table`。联网或完整依赖缓存是必要条件。不要从历史测试目录复制旧 JAR。命中音源可在根目录用 Python、NumPy、SciPy 和 FFmpeg 执行 `python tools/hit_fx.py` 重建。验证环境与正式构建的差异见联合报告（历史交付包）。

---

## CP6 · 内部测试

Java 21 和原 Wrapper。常规构建使用 ./gradlew build。tools/radar_fx.py 可在根目录用 Python、NumPy、SciPy、FFmpeg 重建本轮音效，构建 JAR 无需执行。验收环境与限制见 validation/pulse/REPORT.md。

---

# CP5 构建与验证

使用 JDK 21 和自带的 Gradle 8.14.3 Wrapper。NeoGradle 7.1.38、NeoForge 21.1.235。工程根目录与 gradlew 同级。先在隔离副本中确认 java -version，Linux/macOS 执行以下命令，Windows 将 ./gradlew 替换为 .\gradlew.bat。

```sh
./gradlew clean build
./gradlew runGameTestServer -PxgGameTestNamespaces=arglasses_table
./gradlew runClient
```

安装包输出到 build/libs。首次需要访问 Gradle、NeoForge、Minecraft、Maven Central 以及 build.gradle 声明的 JEI 和 EMI API 仓库。后两者仅为编译依赖。不要把整个源码包放进 mods。

本次实际运行的是离线 build 与指定命名空间的 runGameTestServer。环境使用预置 Gradle 缓存、NeoForm 产物、JEI/EMI API 和外部初始化脚本，发布配置保留原依赖，不附带第三方 API 包。日志中的本地路径已经脱敏。本轮没有完成空缓存在线构建。临时测试驱动已移出，runClient 按正常入口启动。测试证据见 实测记录（历史交付包）。

---

以下为历史版本资料，操作和构建说明以 CP5 章节为准。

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
