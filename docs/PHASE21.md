# ARGlasses 第 21 阶段构建与回归报告

## 基线和构建结果

- 唯一开发输入为本次上传的 `ARGlasses_v0.19.2-alpha_Complete_Source_UNVERIFIED(1).zip`。
- 基线 SHA-256 为 `84d1bbe42e4703d87ff6853c61d9fd2a5557bcdd05eddc047335ec2debbb10d2`。
- 目标为 Minecraft 1.21.1、NeoForge 21.1.235、OpenJDK 21.0.13.1、Gradle 8.14.3 和 NeoGradle 7.1.38。原项目仓库、插件和依赖继续使用。
- 本轮补齐官方 Wrapper JAR。Wrapper 和缓存 Gradle 二进制发行 ZIP 的 SHA-256 均匹配 [Gradle 官方发布校验表](https://gradle.org/release-checksums/#8.14.3)。Wrapper 配置中的官方下载 URL 与 SHA-256 保留。
- 第一次离线编译缺少项目本地 Minecraft 版本元数据，补入匹配的已有缓存后进入 Java 编译。第一次完整构建的 NeoGradle 客户端资产任务缺失对象，第二个缓存具有完整资产集，切换缓存后完成全部任务。失败和成功日志均保留。构建过程使用 `--offline`，未排除任何项目源码、测试或者 NeoGradle 任务。本阶段没有验证空缓存联网重建。

| 最终任务 | 结果 | 日志 |
| --- | --- | --- |
| `./gradlew --version` | Gradle 8.14.3，Temurin 21.0.13.1 | `13-final-version.log` |
| `./gradlew clean compileJava --stacktrace` | 清理后重新编译通过 | `14-final-compile.log` |
| `./gradlew processResources` | 通过 | `15-final-resources.log` |
| `./gradlew test` | 测试源码编译和标准任务成功。项目的实际回归由 `check` 下的 JavaExec 任务运行 | `16-final-test.log` |
| `./gradlew build --stacktrace` | **BUILD SUCCESSFUL**，29 项自定义回归任务通过，NeoGradle `testJunit` 为 NO-SOURCE | `17-final-build.log` |

回归包含两款眼镜资源结构、随机名称、装备事务、72 格真实槽位、射线反算、输入状态、物理反馈、扫描地形传播、布局与配置持久化、车辆读数与宿主弹药回退策略。Gradle 报告现有弃用提示，需要在迁移到 Gradle 9 时另行处理。

## 源码与配置修复

| 路径 | 本轮修改 |
| --- | --- |
| `src/main/java/dev/arglasses/compat/mixin/OptionalHudMixins.java` | 新增 Mixin 配置插件，使用当前运行环境的 Mixin 字节码提供器探测声明的宿主类。缺失或不可读时拒绝应用对应注入，避免初始化第三方类。 |
| `src/main/resources/arglasses.compat.mixins.json` | 注册插件，继续把 10 个兼容 Mixin 声明在客户端列表中，已有目标和注入逻辑保留。 |
| `gradle/wrapper/gradle-wrapper.jar` | 补入经过官方 SHA-256 校验的 Wrapper。 |
| `README.md`、`docs/PHASE21.md` | 更新 Wrapper 使用说明并记录实测、构建与限制。 |

用户上传的阶段 20 V0.19.2-alpha 项目源码在补齐缓存后通过 NeoForge 映射 API 的 Java 编译，未发现需要改写的 Minecraft 或 NeoForge 方法签名。独立客户端首次启动实际出现 10 条缺失第三方目标类警告。基于当前 NeoForge 运行所带的 Mixin 0.8.7 API 进行上述修复，最终独立客户端日志不再出现这 10 条警告，现有宿主缺失时仍可进入世界。NeoForge 事件与现有可选适配保持原设计。专用服务端实际加载并启动，验证通用初始化可以在无客户端环境执行。

## 构建产物

- `ARGlasses_v0.19.2-alpha.jar` 由最终 Wrapper 构建生成。大小 **930826 字节**。
- SHA-256 `b80adfcdbe16b38e9ce43b71a5fd97628881f83ceaa410af7e48bd5507d580a2`。
- JAR CRC 通过。包含 315 个 Java 21 class、33 个与项目一致的资源文件，以及正确的 `arglasses` 和 `0.19.2-alpha` 模组元数据。模型、材质、语言、扫描着色器、配方、图标和 Mixin 配置均在包中。
- 运行测试使用同一哈希的 JAR。附带客户端、专服和联装日志及对应实际截图。

## Minecraft 实机与兼容

| 场景 | 实际结果与边界 |
| --- | --- |
| 独立环境 | NeoForge 21.1.235 客户端进入本地单人测试世界。独立专服到达 `Done`。 |
| 眼镜与 HUD | 实机确认已佩戴双眼式的状态投影、弓箭读数和布局编辑器。左眼单片式模型通过资源检查及几何回归。 |
| 72 格全息背包 | E 观察、Alt 打开服务器容器、点击拾取并把 16 石头移到相邻格、查看提示、Alt 返回观察、F5 切换第三人称、关闭和打开布局编辑器。自动回归另覆盖投影命中、背包状态及布局基准。 |
| 扫描 | 在平地实际触发扫描。捕获青蓝地表网格、目标外轮廓和目标卡。坡面传播由回归程序覆盖。 |
| TaCZ 1.2.0 | 客户端和专服联装。服务器实测弹匣 9→5→30，依次为射击和换弹，切换槽位后原枪数字退出。该联装场景保留了 TaCZ 原生弹药层，未确认 AR 自定义面板成功接管。 |
| PhoneCore 0.2.0 | 客户端和专服联装。副手持机按 P 打开、Alt 切换鼠标、P 关闭，正常返回游戏。 |
| CustomHUD 0.0.1-test | 客户端实机联装。可见其生存状态、快捷栏与生物 HUD，PhoneCore 打开和关闭时界面继续工作。其他版本未运行。 |
| 跨模式 | 联装场景实际执行原版船挂载和下船、地狱与主世界往返、死亡与重生。保留物品规则下服务端读回已装备双眼镜和扩展仓。原版船验证的是未知载具回退。 |

## 尚未完成

- **UNVERIFIED** · Superb Warfare、DNV、YSM、AR Recon Bird、Create、Clockwork、Valkyrien Skies 缺少本次可用测试组合。联装、挂载炮口、切座、弹道接管以及 YSM 实际头骨渲染未执行。
- **UNVERIFIED** · TaCZ 自定义 AR 面板的接管、镜内渲染及单次开火全息冲击时序。基线未发现 ARGlasses 自身的独立 U 型弹药指示，本阶段保留现有武器卡和宿主回退。
- **UNVERIFIED** · 左眼眼镜戴取动画、长时间压力测试、背包拖动分堆及 Shift 快捷转移的完整实机覆盖、复杂地形扫描、各模块在多种屏幕比例下的视觉效果。已运行的自动化与实机场景见上表。
