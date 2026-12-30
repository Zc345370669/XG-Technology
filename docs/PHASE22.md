# ARGlasses 第 22 阶段 v0.19.3-alpha

## 构建与产物

唯一源码基线为 `ARGlasses_v0.19.2-alpha_Build_Verified_Complete.zip` 中的 `ARGlasses/`。基线包通过 CRC 检查，未修改的基线完成 `./gradlew --offline clean build --stacktrace`，结果见 `Validation/02-baseline.log`。沿用 Java 21、Gradle 8.14.3、NeoGradle 7.1.38、Minecraft 1.21.1 和 NeoForge 21.1.235，使用已有依赖缓存。构建和运行日志按实际执行顺序保留。

| 最终任务 | 结果 |
| --- | --- |
| `clean compileJava --stacktrace` | 通过，见 `49-delivery-compile.log` |
| `processResources` | 通过，见 `50-delivery-resources.log` |
| `test` | 任务通过，编译了测试源码，见 `51-delivery-test.log` |
| `build --stacktrace` | BUILD SUCCESSFUL，29 项 JavaExec 回归任务通过，见 `52-delivery-build.log` |

中途已有回归发现过一项低弹阈值变动。恢复原有阈值后，原测试与新增超容量回退断言均通过。NeoGradle 的 `testJunit` 为 NO-SOURCE，项目的回归由 `check` 下的独立 Java 程序实际执行。覆盖库存和装备事务、射线反算、布局、配置、物理反馈、地形扫描、弹道计算与载具规则。

最终构建生成 `ARGlasses_v0.19.3-alpha.jar`，937,241 字节。SHA-256 为 `3483daed4eb3b142a6d340c0f4382051e989f72e54560a06bb2d505ce91cb108`。JAR 通过 CRC 检验，包含 318 个 Java 21 class、33 项资源，元数据为 `arglasses` 和 `0.19.3-alpha`。231 个基线项目文件全部保留。模型、图标、材质及语言等美术资源逐字节一致。左眼单片、双眼式、原图标与左眼迁移别名均沿用原包。

## 源码变更

| 文件 | 变更与依据 |
| --- | --- |
| `display/WeaponReadout.java` | 使用 TaCZ 1.2.0 原生客户端面板同样的客户端枪械索引。弹匣数字使用弹匣实装数量，单独保留上膛状态。前次联装实机出现过 31/30，最终复测为 30/30。 |
| `display/TaczPanelSource.java` | 将枪械 ID 查询复用于绘制提交和开火事件校验。未知 ID 安全回退。 |
| `display/WeaponPanelPolicy.java`、`WeaponPanelChecks.java` | 弹匣读数超出容量时保留宿主弹药层。增加 30/30 通过与 31/30 回退的断言。 |
| `ui/TaczAmmoHud.java` | 弹药面板使用最多 16 段的 U 型显示，保留数字、容量、备弹、换弹与原有 HUD 接管事务。现有性能诊断开关显示宿主已取消、成功提交或回退的原因。 |
| `hologram/WeaponImpulseTracker.java` | 按实际 TaCZ 1.2.0 `GunFirePostEvent` API 可选绑定。只处理本地玩家客户端事件，切回游戏线程后校验玩家、快捷栏和枪械 ID。服务端事件、远端射手和换弹不会触发该入口。事件可用时暂停弹量推断，事件缺失时继续沿用基线的保守回退。 |
| `ui/VehicleHud.java` | 各载具面板在有限投影坐标及画面边缘检查通过时才算完成绘制。至少一个机体或行驶面板绘制且展开到读数可见的阶段后，才能隐藏个人 HUD。挂载武器的宿主事务保留。 |
| `scan/Targets.java`、`scan/TargetPanels.java` | 排除玩家正在乘坐的车辆。实机乘客位原有重复载具卡。卡片提交前重新确认目标，过期运动样本在游戏时间回退时同样失效。 |
| `compat/Compatibility.java`、`ui/ClientEvents.java` | PhoneCore 状态在客户端断开后解除世界和玩家引用。主刻入口复用当前手机归属判断，反射失败安全回退。 |
| `compat/mixin/OptionalHudMixins.java` | 使用当前 ModLauncher 支持的字节码读取模式。基线探测请求未变换字节码，实际服务会抛出参数异常，因此宿主在场时也会跳过兼容注入。改用与 Mixin 自身类解析一致的模式。 |
| `compat/CustomHudOwnership.java`、`compat/mixin/CustomHudMixins.java`、`arglasses.compat.mixins.json` | 将 CustomHUD 防御行纳入护甲归属，并接入已核对的第一人称武器绘制方法。载具面板完成可见读数后，会让重叠的个人防御与手持武器面板暂时让位。编辑器预览与普通游戏使用原逻辑。 |
| `build.gradle`、`neoforge.mods.toml`、`README.md`、`ARCHITECTURE.md`、本文件 | 更新版本和阶段说明。Gradle、网络协议、可选依赖声明、模型、资源与原有功能保留。 |

## 实机和联装

测试用真实 NeoForge 客户端、虚拟显示器及本地专服。客户端窗口为 720×520、GUI 缩放 2。各轮运行所用 JAR 的哈希记录在 `Validation/*.sha256`。截图及日志含本阶段各轮实际结果。

| 场景 | 实际结果和边界 |
| --- | --- |
| 独立客户端与专服 | 独立客户端用交付 JAR 加载并进入单人存档，复测背包。本阶段独立客户端亦在实机验证轮触发扫描。联装专服用交付 JAR 到达 Done，客户端实机登录。无可选宿主的客户端未出现 ARGlasses 的缺类错误。 |
| 眼镜与存档 | 两款眼镜出现在实际测试。双眼款启动投影，原版背包 Shift 点击摘下，再装备左眼款。服务端读回 `arglasses:left_glasses`、随机名种子及 45 格扩展仓。维度往返和死亡重生使用测试存档，保留物品配置后再次读回眼镜与扩展仓。 |
| 72 格背包 | 实测 E、Alt、三维槽位命中、Tooltip、16 石头拆成 8+8、重新合并、Shift 移到主背包、重开存档保留数量、拖拽平均分配、第一与第三人称切换及暂停恢复。合成区、装备槽、人物与快捷栏可见。旋转缩放和过渡阶段命中由自动回归覆盖；未逐一实机测试每种布局与合成操作。 |
| TaCZ 1.2.0 | 在无 CustomHUD 的候选验证轮，AR 层实际接管，显示满弹匣 30/30、备弹、U 型刻度、换弹和切枪。服务器确认弹量 30→24→30。开火样本触发视觉事件，换弹期间无此事件。诊断记录的是 TaCZ 客户端开火事件，连发客户端事件数与服务器实际消耗无需相等。交付 JAR 的独立 TaCZ 回合中，服务端复测 30→19→30。该回合首次重生并装备左眼款后，截图仍由 TaCZ 原生层绘制，AR 接管与开火冲击的证据来自候选验证轮。CustomHUD 抢先处理原层时遵循现有绘制归属。 |
| PhoneCore 0.2.0 | 实机副手持机、P 打开、Alt 鼠标模式、P 关闭，观察手机画面及回到游戏镜头和 HUD。候选轮观察背包打开时手机接管，手机交互时无 AR 容器抢占。 |
| CustomHUD 0.0.1-test | 同客户端联装，日志确认 FPS、快捷栏、状态效果等兼容 Mixin 应用。测试第一人称、F5 后右键瞄准与恢复，以及载具 HUD 的绘制归属。其他发行版未联装。 |
| Superb Warfare 0.8.9.2 | 使用 Kotlin For Forge 5.9.0。实测 LAV-150 驾驶、乘客第 2 座、开炮、车速变化、挂载炮与机枪切换、下车和移除实体。读取弹药、车体状态和提前量，日志记录了真实炮口快照及截获解。交付 JAR 的联装复测在 `53-delivery-server.log` 中确认第一格炮弹 64→54，`54-delivery-compat-client.log` 中确认 Cannon→MachineGun 的挂载解。乘客位修复后不再额外显示当前车的扫描卡。带弹药车上的实际射击导致储备降低及测试实体命中。空弹时仍由宿主给出告警。 |
| AR Recon Bird 0.54.0-alpha | 客户端和专服联装，实际生成实体并从服务器读回坐标。实时影像/投影共享和完整侦察任务未验证。 |
| 扫描与反馈 | 实机触发平地水波、青蓝网格和实体轮廓/卡片，验证步行、跳跃和视角变化后投影仍可用。地形上坡、下坡、反复开闭和反馈边界由自动回归额外覆盖。 |

Superb Warfare 测试中，最初 Maven 的 Kotlin 包只有库组件，随后完整 5.8.0 包与当前加载器发生 `net.neoforged.fml.Bindings` 缺失。换用完整 5.9.0 成功启动。1 GB 堆在多模组资源加载时不足，复测使用 3 GB。日志保留了实际失败和恢复。兼容测试用的第三方文件未随发布 ZIP 分发。

## 尚未验证或存在的限制

- DNV、YSM、Create、Clockwork、Valkyrien Skies 未实机联装。YSM 原版头骨适配和物理平台挂载炮口使用基线实现。
- TaCZ 仅验证了本轮所用 AKM 与联装组合。高级镜片 PiP、各类型枪械和高延迟下的视觉反馈未逐一测试。挂载开炮和车速已验证，挂载视觉冲击的每发时序仍未单独计量。Superb Warfare 原生速度与告警保留，在小窗口下会与载具面板局部重叠。最终联装截图中，驱动位仍出现手持 AKM 标签，部分宿主绘制尚有重叠。
- 扫描复杂地形、远距多目标、配置组合的实机场景仍可扩充。未做长时压力测试或多种显卡的渲染性能采样。联装日志中的 Mojang 外网认证、宿主资源路径与 GLSL 警告存在于本地测试环境，当前场景仍完成启动和交互。
