# ARGlasses v0.19.8-alpha 架构

Minecraft 1.21.1，NeoForge 21.1.235，Java 21。通用注册和客户端事件分别进入，专服不会初始化 HUD 或 OpenGL。

```mermaid
flowchart TD
    Core["核心与装备"] --> Store["背包与原版容器"]
    Core --> Upgrade["升级与扩展"]
    Core --> Events["客户端事件调度"]
    Compat["兼容与性能策略"] --> Events
    Display["智能显示与空间调度"] --> Render["3D 全息投影与材质"]
    Events --> Display
    Events --> Features["状态 HUD、战斗与导航"]
    Events --> Targeting["目标分析、扫描与弹道"]
    Features --> Render
    Targeting --> Render
    Store --> Render
    Editor["全息布局编辑器"] --> Render
    Editor --> Display
```

| 一级模块 | 实际入口及职责 |
| --- | --- |
| AR 核心 | ARGlasses 注册物品、附件、组件与网络。ClientEvents 合并佩戴、相机归属和 GUI 状态，SpaceBackpack 管理双视角。 |
| 3D 全息渲染引擎 | SpatialPlane 生成投影、逆映射和每面深度映射，SpatialMotion 实现阻尼，HologramRenderer 管理绘制作用域、空腔几何与材质。 |
| 基础状态 HUD | PlayerHologram 读取真实状态，HologramHotbar 绘制快捷栏，HudReadouts 绘制准星及警告。EffectPanel 使用 EffectGlyphs 的字形边界布局等级、图标和倒计时。 |
| 武器与弹道 | WeaponReadout 读取弹药；VanillaTrajectory、GameIntercept 和 AimOverlay 沿用已有飞行参数接口。 |
| 全息背包 | BackpackWatch 只读同步扩展仓，BackpackMenu 管理权威交易，BackpackScreen 复用原版操控。BackpackLayout 和 BackpackCanvas 供观察与互动共用。 |
| 目标分析 | Targets 缓存观察与锁定，TargetScanner 消费数据，CombatDisplay 消费真实伤害事件。 |
| 扫描与环境感知 | Pulse 管理径向发现，ScanWorld 绘制球面条带、表面响应和空间识别框，ModelHalo 继续管理实体外轮廓。危险与环境亮度依据实际原版状态。 |
| 导航与信息 | SmartDisplay 保存当前世界的临时标记，PlayerHologram 同时显示既有方位坐标和标记距离。 |
| 智能显示管理 | HudModule 集中注册屏幕投影描述，DisplayProfile、SmartDisplay 和 Visibility 决定显示，HudSpace 负责放置、避让与亮度。 |
| 全息布局编辑器 | LayoutEditor 管理通用布局，BackpackEditor 负责背包直接编辑，ProjectionScreen 调节策略及材质，YsmCalibrationScreen 管理模型/款式档案和实时预览。 |
| 升级与扩展 | Upgrades 服务端校验，原版物品组件保存等级，UpgradeConsole 提供入口。 |
| 兼容性与性能 | Compatibility 决定绘制与输入归属，YsmBridge 提供版本限定的可选头骨与副手采样；画质预算、排序、离屏裁剪由各自调度层执行。 |

[绘制、输入和持久化](docs/architecture/spatial-and-state.md)

[第九阶段的避让、照明、性能与输入快照](docs/architecture/phase-nine.md)

[统一眼镜槽、旧物迁移与容器输入](docs/architecture/equipment.md)

[YSM 头部变换、校准档案与装备连接线](docs/architecture/ysm.md)

[双视角背包输入、三维投影和扫描](docs/architecture/phase-twelve.md)

[第十三阶段双模式扫描、地形水波和目标信息](docs/architecture/phase-thirteen.md)

## 第十四阶段

固定准星、水平提前量菱形、垂直补偿和世界落点使用各自的显示锚点，共享真实观测和弹道采样。兼容诊断与状态读数不改变玩家视角或第三方操作状态。详见 [瞄准与读数流程](docs/architecture/phase-14-aim-and-readouts.md)。

## 第十五阶段

扫描波、全身轮廓和悬浮情报卡共享实体标记，轮廓和卡片分别计时。库存读数和瞄具读数各自降级。详见 [扫描与瞄具](docs/architecture/phase-15-scan-and-optics.md)。

## 第十六阶段

镜内和主画面共享扫描结果，分别使用宿主提供的摄像机和私有模型遮罩。弹道数值组件独立保存。详见 [镜内扫描与弹道布局](docs/architecture/phase-16-pip-and-ballistic-layout.md)。

## 第十八阶段补丁

空腔材质供属性槽、状态效果、快捷栏、背包、装备、扫描卡与升级控件共用。面板逐帧确定投影，单个顶点复用同一深度映射。背板与侧壁先于物品、字体和边缘柔光提交。背包命中继续反投影到原版容器槽位。详细说明见 [三维空腔与文字分层](docs/PHASE181.md)。

## v0.18.2 武器面板

WeaponReadout 和 TaczPanelSource 在客户端 tick 读取武器与主手槽位。TaczAmmoHud 将同一份状态交给共享 HologramRenderer。只在核心数字提交成功后，ClientEvents 才取消 TaCZ 命名信息层。WeaponPanelScreen 使用独立模拟状态预览，保存数据仍进入 ProjectionSettings。

## 0.18.3 载具显示数据流

```mermaid
flowchart TD
  A["本地玩家当前座位"] --> B["载具适配器"]
  B --> C["只读同步快照"]
  D["HUD 接管和独立布局配置"] --> E["载具 HUD"]
  C --> E
  E --> F["共用深度几何"]
  E --> G["同帧宿主数字确认"]
```

适配器通过实际宿主版本识别地面、固定翼、直升机和水面舰船。每个客户端 tick 获取一次快照。矩阵投影及世界空间扫描仍使用既有入口。武器确认仅覆盖已核对的独立数字方法，其他宿主组件继续运行。布局编辑器以独立样例入口调用相同面板渲染。

## 0.18.4 载具弹道与玩家模型锚点

```mermaid
flowchart TD
  A["宿主座位与发射配置"] --> B["载具只读快照"]
  B --> C["逐 tick 弹道求解"]
  D["可见目标运动采样"] --> C
  C --> E["主相机投影与几何提示"]
  B --> F["个人 HUD 生命周期"]
```

`MountedAim` 与 `VehicleHud` 共享座位上下文，前者只读取宿主游戏数据。目标选择按节奏运行，按局部区域和候选预算限制。弹道分析与瞄准提示不接管宿主锁定。普通显示不绘制路径。装备连线由 `AvatarJoints` 在实际玩家预览绘制时采集，`BackpackCanvas` 将原槽位投影连接到同一 GUI 视域的采样点。

## 跨模式显示顺序

- 世界主渲染通道先捕获扫描面板和炮口投影。载具适配有效且具备可信炮口时，挂载预测优先，手持预测缓存随之清除。
- GUI 前置事件绘制载具机体和运动面板。只有本帧成功绘制的当前载具面板才取得个人状态 HUD 归属。
- Superb Warfare 原生武器层单独提交同帧弹药替代。宿主中央准星、原生告警及未能替代的图层继续由宿主绘制。
- 世界、玩家对象、菜单、视角、载具、座位及武器切换在各自作用域清理缓存。扫描样本按实体身份和采样时效提供给挂载解算。
- 背包观察模式保留游戏输入。Alt 请求服务器容器，使用相同的空间投影和命中几何。其他界面抢占时撤销尚未抵达的交互请求。

## v0.19.3-alpha 枪械与载具交接

- TaCZ 客户端索引提供弹匣、备弹与绘制需要的读取入口。图层在当前帧完成提交后才替换宿主弹药信息。上膛状态单独保存，U 型分段与数值使用同一弹匣数量。
- 开火反馈从可选宿主事件进入游戏线程，校验当前玩家、槽位与武器 ID，再提交视觉冲击。事件 API 缺失时使用已有弹量回退路径。
- 载具机体或行驶面板通过投影边界检查并提交可见读数后，个人 HUD 才交出归属。扫描过滤当前载具，保留它的载具专用读数。

## v0.19.4-alpha 枪械与载具 HUD

逐元素提交与恢复、宿主入口范围及空间投影规则见 [第 23 阶段](docs/PHASE23.md)。


## 第 24 阶段 HUD 接管

`WeaponVehicleHudTakeoverManager` 负责帧内提交、消费及诊断观察。宿主资源、绘制环境和当前持有的物品或载具都通过验证后，`HostReticles` 在原有绘制锚点显示白色全息准星。未匹配或绘制失败时执行原调用链。动态模式的附加中心像素只在同一图形对象、同一载具和同一帧已有成功提交时省略。

TaCZ 的准星缓存按本地玩家、手持栈与游戏刻读取，独立于弹药容量解析。载具座位、准星状态与弹道读数沿用已有模块。专服无客户端注入，DNV 共享路径的版本及数据约束和实测范围见 [第 24 阶段](docs/PHASE24.md)。

设置入口为 **H → 投影 → 接管 → HUD 接管诊断**。界面显示打开菜单前最后一个游戏帧的分项状态，关闭菜单回到游戏即可更新。诊断不会写入运行配置，切世界及死亡清除帧数据。

## 第 25 阶段 HUD 分项

实体制导框沿用宿主实时投影位置与真实状态。LAV-150 当前直供弹使用同帧弹量凭据做分项去重。车体 FE 仪表由当前同帧可见的全息面板提供接管资格。诊断状态来自实际调用。接管范围见 [第 25 阶段](docs/PHASE25.md)。

## 第 27 阶段锁定动画

HostGuidance 在既有可选宿主入口采集真实进度和身份，LockMotion 管理帧间连续变化。寻的、确认、实体位置与宿主生命周期分离于动画时钟。只有确认且完全重合后发起融合，完成融合后才收缩四角。详见 [第 27 阶段](docs/PHASE27.md)。
