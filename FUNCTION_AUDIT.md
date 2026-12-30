# 第 39 阶段 · Checkpoint(8)

本轮以 Checkpoint(7) 为唯一源码基线。[本轮变更、验证矩阵与限制](CHECKPOINT_8.md) · 本轮证据（历史交付包）

## 以下为早期检查点记录

# 第39阶段玩家反馈返修与功能审计

基线为 Work Checkpoint(4)，Mod ID 为 arglasses，版本为 0.20.13-fusion-alpha。安装文件位于 release。本轮 Gradle 使用 Java 21、8.14.3 Wrapper、NeoGradle 7.1.38 和 NeoForge 21.1.235，使用缓存的游戏映射与指定版本 JEI／EMI 编译接口。执行 build -x check 和 checkHudTakeover、checkPhaseTen、checkPhaseEleven。原始输出与本轮截图在 validation/repair 中。

## 玩家反馈的调用链

| 功能 | 入口、条件与变更 | 证据及适用范围 |
|---|---|---|
| 佩戴与自动启用 | Equipment.worn → ClientEvents → 当前模块所有权及布局可见性。持续尊重明确保存的 OFF 和 HOST | 本轮 Lv.0 佩戴、射击与摘下使用实际客户端。没有玩家原配置，不能确定该实例的每个开关来源 |
| 数字弹药、换弹和信息栏 | Hotfix 在 mods.toml 声明 1.2.0-hotfix。原先启动期 Mixin 与运行期适配器均拒绝该字符串。共用 HostVersions 后，两条路径均接受这个确切版本。数字独立检查当前量，扩展读数失败时保留宿主可用的基础信息 | 基线 JAR 配同一 Hotfix 复现两个元素一直未提交。修复 JAR 实射 24→23，备用 52，进入 TACTICAL_RELOAD_FEEDING。分别关闭信息栏和数字均走对应回退，摘镜恢复。见 baseline-tacz.log 与 tacz.log |
| 诊断 | 现有 TakeoverDiagnostics 显示 TaCZ 版本、公共读取接口状态及打开界面时的佩戴状态，同时保留每项绘制结果与原因 | 编译和接管定向测试通过。诊断页多语言长度尚待人工核对 |
| E 背包与 Alt | 原版背包键 → SpaceBackpack → 世界内观察模式 → Alt 请求服务端 BackpackMenu。移除了仅凭安装 Curios／库存整理／配方浏览器就让出整个背包的判断，保留 Shift 辅助入口与玩家归属设置 | 生存模式实机装 Curios 9.5.1、JEI 19.27.0.350，收到真实键盘事件后进入观察和交互模式。见 retry-audit-bag-survival.log。首选 Curios 较新版本要求 NeoForge 21.1.265，保留预加载失败日志 |
| 布局控制台与分栏 | 原武器列表第九、十行与固定预设区重叠。导航树、预设、投影设置现在共用一份可滚动行表。左栏按翻译文本和缩进测宽，预览计算及命中使用剩余空间，页底固定。滚轮、拖动滚动条、Ctrl+M 和鼠标设置入口共用编辑器 | 本轮客户端验证分类点击、列表滚动、底栏不拦截列表滚动。截图含初始与操作后的画面。所有语种与极端分辨率的逐像素验收仍待进行 |

## 其余系统逐项状态

下列记录指向保留的调用入口和最近适用的证据。历史证据范围以包内原日志、截图和 INCREMENTAL_STATUS.md 为准。

| 功能 | 源码入口及使用条件 | 实现、验证与已知限制 |
|---|---|---|
| 增强枪械配件 | TaczPanelSource → 武器信息栏，PipCapture 限定相机上下文 | 基础配件清单已有。独立增强配件宿主的安装／拆卸及其覆盖层接管未全面实测 |
| 过热、蓄力 | WeaponEffectsHud 按宿主提供的有效读数绘制 | 保留热量环及蓄力动画。此次 Hotfix 的 AK47 实测未覆盖热量和蓄力武器 |
| 弹道、落点和提前量 | AimOverlay、MountedAim 读取实际弹丸、平台和目标 | 沿用原版轨迹与限定载具记录。移动射击命中精度未完整验收 |
| 锁定 | Targets → LockMotion，仅真实锁定确认后播放收缩 | 定稿动画保留，本轮未重测 |
| 载具仪表 | VehicleAdapters → VehicleHud，按当前座位及数据绘制 | 沿用 stage39-dedup 中的 LAV-150 和 A-10A 座位实测。更多炮手位待测 |
| 环境及生物识别 | Targets、TargetScanner 按真实命中及扫描状态更新 | 读取和绘制入口保留，未逐实体重测 |
| 主动扫描 | HologramInput → ScanGesture → Targets／PulseNetwork | 有 Lv.0 范围与定向扫描历史实机截图 |
| 快捷栏与双布局 | HologramHotbar、HologramRenderer、LayoutSettings 与模块风格选择 | 原 PURE／ARMOR 截图保留。本轮 GUI 定向检查覆盖两种风格配置及逆投影 |
| 立体工作台 | BackpackMenu → BackpackCanvas，服务端计算结果 | 沿用材料、成品与反向翻转实机记录。本轮仅重测到达所属背包菜单 |
| XG Storage | WarehouseService 验证授权、库存及额度，WarehouseRecovery 保护未完成写入 | 沿用 7 项仓储 GameTest。跨多个存档文件的自动对账、多人压力尚未完成 |
| JEI | HoloJeiPlugin → RecipeViewerTransfer → 服务端全息合成 | 插件加载与背包共存已测。继承共享配方填充与批量合成实测。独立 3D 查询和作弊取物尚未完成 |
| G 转盘 | RadialMenu → 场景动作或已有界面 | 保留既有快捷入口与实机截图，本轮未更改 |
| F8 地图 | HologramMapScreen → 地图数据与机械鸟指令 | 历史实机覆盖地图显示，全部共享／隐私组合未逐项覆盖 |
| 机械鸟与摄像头 | BirdCameraView、ReconContacts 与窗口投影按实际相机通道绘制 | 沿用部署、限定跟随、相机与 UUID 索引实机记录 |
| 科技与 TP | PlayerTech、TechLedger 与 TechTerminal，通过服务端调整 | 沿用既有生存／创造隔离及可逆点数记录。此次未改变账本 |
| YSM 佩戴 | YsmBridge 在可用宿主下校正头部变换 | 本轮定向测试通过参数及缺失宿主回退。真实自定义模型仍受上轮记录的原生组件环境限制 |
| 第三方适配 | OptionalHosts、OptionalHudMixins 与各专用适配器 | 本轮实测宿主见上表。Create 系附属、女仆和其他物理模组组合未逐一实测 |
| 网络、权限及存档迁移 | CoreNetwork、服务端设备／仓储处理器、旧数据读取 | 本轮内置服务端菜单通过。沿用既有持久化记录，未用玩家生产存档执行迁移或进行双客户端压力验收 |

## 配置与验收边界

现有配置读取将缺省启用键按开启处理，保留显式 false、宿主优先及隐藏布局。缺少来源标记的旧 false 无法区分玩家手动关闭与旧版本保存的默认值，因此保留原值。实机使用测试世界副本和测试角色，由夹具配发设备并指定游戏模式。新建无作弊世界从采集材料开始的完整生存流程，以及玩家原始配置的直接迁移，仍待验证。

创造模式专项在移除 JEI 与 Curios 后，使用全屏及 GUI 缩放 3 运行。生存专项使用窗口模式和 GUI 缩放 2。两种配置分别取得世界内背包、Alt 交互、布局控制台及操作分类后的截图。截图和客户端日志来自已构建 JAR 的独立游戏实例。游戏内物理键触发 E 和 Alt，分类点击和滚动调用运行中的 Screen 输入方法。

本环境离线游戏账户的身份服务、部分原版图标与音频资源未能加载。运行中的 HUD、容器、配方插件和真实宿主武器使用了实际数据。证据目录中的日志包含失败与成功的运行记录，可用 FIELD_QA 定位各场景断言。

## 配件装拆

首次夹具向 AK47 安装 sight_sro_dot，HUD 等待超时。核对 Hotfix 自带的 AK47 配件表后改用其允许的 sight_552。运行中通过 TaCZ 的 installAttachment 和 unloadAttachment 修改实际物品并同步，客户端断言 HUD 读取的名称列表先出现该配件、再移除，退出成功。证据为 retry-attachment.log、scope-installed.png 和 scope-removed.png。该用例覆盖 TaCZ 基础瞄具，第三方增强配件自身界面仍需单独实测。
