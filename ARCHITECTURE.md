# ARGlasses 统一架构

```text
NeoForge
  |
  +-- ARGlassesMod
       |
       +-- core.network ---- Requests, BirdNetwork, CameraSessions
       +-- core.device ----- 物品组件 UUID、设备类型、能力
       +-- core.permission - 控制、观看、配置、管理员
       +-- core.persistence  主世界设备目录、维度索引、观看授权
       +-- core.config ----- 离屏画质和最小化状态
       +-- migration ------- 旧注册 ID 映射
       |
       +-- 眼镜 equipment -> projection / display / scan / ui
       +-- 机械鸟 reconbird.entity -> reconbird.module
       |                                |
       |                     flight / navigation / recon / storage
       +-- integration.connection <-----+
                    |
           client.camera -> projection.SpatialPlane -> 原布局编辑器

display / ballistic / vehicle / compat
    |         |          |          +-- YSM 头部变换
    +---------+          +-- 原版、Superb Warfare、Doggie's New Vehicle
    |
    +-- TaCZ 及其他已提供可信参数的武器
```

## 初始化与设备

入口 `dev.arglasses.ARGlassesMod` 绑定旧注册映射、注册表和 NeoForge 事件。眼镜沿用 `equipment`、`projection`、`storage`、`ui` 等基线包，机械鸟迁入 `dev.arglasses.reconbird`，保留飞行、路径、控制、存储、侦察的模块接口和中文说明。所有只在客户端运行的事件和 Mixin 通过物理侧隔离。

`DeviceType` 定义能力组合，`DeviceIdentity` 保存设备 UUID，`GlassesNames` 使用统一种子、原词库和颜色。机械鸟部署后用同一 UUID 作为实体 UUID，回收时连同种子和自定义名称保存。实体的飞行与任务数据通过现有 `BirdModules` NBT 保存，旧 `Owner` 键继续兼容。眼镜的装备和收据沿用原附件 ID。

## 飞行、权限和网络

`BirdModuleManager` 在实体主线程按原顺序调度飞行、导航和任务模块。原 `BirdRequest` 校验会话、拥有者、序列号、距离、同维度和流量。实体同步字段传送姿态、任务和遥测。融合 `CameraSessions` 验证眼镜装备和观看权限，会话状态按变化发送，客户端每 20 刻刷新租约。服务器已确认且可见的跟随目标通过 `integration.targetsharing.SharedTarget` 更新，数据 30 刻后失效。玩家选择写入持久数据，观看授权和设备最后部署维度写入主世界 SavedData。断线删除临时租约。设备在其他维度时，权限通过后同步暂停状态。

## 全息摄像头

服务端 `CameraSessions` 在会话刷新之外每 5 刻检查设备部署、同维度、存活、所有权或观看授权、距离与区块是否可用。客户端 `ReconWindow` 核对当前世界、服务端选中设备 UUID、眼镜与视角策略。首个有效画面到达后，窗口在原布局中展开。回收、失效、望远镜及全屏专注可停止附加捕获。失效渐隐只绘制短暂的发光边沿，旧帧立即作废。

```mermaid
flowchart TD
    Lease["服务端设备与观看授权"] --> Capture["ReconWindow 离屏捕获门控"]
    Mesh["原模型头部与 camera_primary"] --> Rig["BirdLensRig"]
    Look["显式全屏中的本地鼠标"] --> Rig
    Motion["实体运动、飞行阶段与冲击"] --> Rig
    Rig --> Full["全屏 Camera 与 GameRenderer"]
    Rig --> Off["ReconCameraRenderer 独立色彩缓冲"]
    Capture --> Off
    Full --> Detect["识别头部八角点，分别使用当前投影"]
    Off --> Detect
    Detect --> Page["全屏叠加或窗口纹理坐标"]
    Page --> Window["SpatialPlane 画面、边框及命中测试"]
```

`BirdLensRig` 用渲染端的骨骼动画采样 `root → body → neck → head → camera_primary`。使用实体模型的翻转、模型比例和插值体轴，沿已验证的光轴微移。相机点与鸟体之间射线遇到方块时，将镜头收回至障碍前。两个视图同用水平 FOV 及该帧姿态，各自按画幅换算为原版使用的垂直 FOV。识别只在 `BIRD_FULLSCREEN` 和离屏捕获上下文投影。主玩家画面继续使用原版镜头和 FOV。

移动差分在客户端实体刻采样。飞行阶段决定振幅，角速度决定侧倾，速度、加速度和伤害边沿提供其余反馈。`BirdLensMotion` 按真实帧间隔指数衰减，在镜头角度及位移反馈中分别应用观察平滑、阻尼和回位。以实体轨迹估算的气流只属于视觉层。布局投影的玩家惯性在合成端另行计算，不写回鸟体、世界物理或遥控航向。离屏目标仍用原有分画质缓存。

`ReconBirdItemRenderer` 通过 NeoForge 客户端物品扩展实现同一模型的各物品显示场景，共用原有 UV、纹理和光学件。资源重载使烘焙缓存失效。各场景的物品变换设在 `models/item/recon_bird.json`。服务端仍使用原登记的设备 ID 和 NBT。

## 双行枪械 HUD 与惯性

`ui.StackedAmmoHud` 是 TaCZ 和卓越前线手持枪械的共享投影入口。各自读取原武器状态，只有可信显示已提交时才取消原宿主的弹量层。动效由 `display.AmmoMotion` 维护，服务器同步的弹量下降且具有真实开火证据才提交冲量。普通射击数字沿同一弹簧叠加速度，`before / 10 > after / 10` 判定跨十位。容量变更和切枪重置样本。换弹中断保留真实弹量，装填完成后的亮度变化需要确认弹量实际增加。

`hologram.ProjectionFeedback` 从相机转动、运动差分、武器反馈、载具滚转和实际爆炸包收集输入。`PhysicalResponse` 保留快层和延迟层，连续强冲击达到阈值时隔离出两条青蓝边框。投影绑定到布局的视差和单项动画强度，并随深度改变位移权重。移动冲击与同刻爆炸推力去重。交互背包和布局编辑暂停全局物理位移，准星中心及世界坐标弹着点保留真实基准。地震或外部冲击适配器可在主线程提交测得的世界方向加速度。

`client.camera.ReconPanelProjection` 将摄像头中心平移与旋转分开，纹理、边框和识别框在同一平面合成。编辑器使用同一平面的逆投影做拖动命中。外接矩形超出屏幕时由视口裁切，避免锚点被挤向另一侧。

## 卓越前线仪表

`vehicle.SuperbVehicleAdapter` 在客户端匹配真实座次、当前武器和供弹模式，返回不修改宿主的 `VehicleReading`。`ui.VehicleHud` 通过原有空间面板绘制弹药、车体、速度、能源和武器状态。普通宿主仪表只在当前载具和当前帧的全息替换成功后消隐。手持枪械继续使用原双行弹簧与武器栏。

`ui.SuperbHudTheme` 在宿主 `CommonOverlay` 的当前绘制范围内处理文字及颜色纹理调用。作用域由同一个图形对象识别，绘制结束恢复原状态，兼容回退仍可调用宿主。敌我色、风险状态及专业光学或火控的语义由宿主保留。

## 多物理弹道

```mermaid
flowchart TD
    Vanilla["已识别的原版弹丸"] --> Solve["统一发射与逐刻求解"]
    Gun["TaCZ 已同步的真实弹丸"] --> Solve
    Vehicle["卓越前线 · 宿主炮口矩阵与武器过程"] --> Solve
    Context["物理环境 · 受力证据"] --> Solve
    Solve --> Trace["已加载世界分段碰撞"]
    Solve --> Motion["目标运动与领先角"]
    Trace --> Hud["可视化与可靠性门限"]
    Motion --> Hud
```

弹丸速度、重力与阻力按来源确定，原版弓和三叉戟与蛋、雪球、药水具有各自的发射规则。TaCZ 在复杂实体同步完成后读取真正生成的子弹，短期显示实测弹道的参考。炮塔和飞机使用对应武器在当前机体上的宿主发射矩阵。按枪炮发射规则决定是否继承速度，载具的运动与弹丸环境力独立。

`physics.BallisticPredictor` 将宿主弹道、挂点、环境和目标运动送进逐刻求解。实体脚本、不同维度、超时、错误参数及未加载区块都可能限制精确预测。无证据时保留可确认的信息。预测只改变客户端绘制。

## 增加功能

增加设备能力时先修改 `DeviceType`，在设备所属包实现功能。协议经 `CoreNetwork` 统一注册。修改布局需同步默认值、UI 预览、国际化及布局回归。新增武器应先核对发行版真实数据与发射周期，再扩展环境与武器适配器。修改公共接口时同步 README 架构图、此文和相关中文 JavaDoc。

## v0.20.4 武器能力与摄像窗

```mermaid
flowchart TD
    Held["当前物品或炮位"] --> Native["已核实的宿主字段"]
    Providers["可选能力提供方"] --> Channels["独立热量和蓄力快照"]
    Native --> Channels
    Native --> Ammo["现有弹药和换弹读数"]
    Channels --> Motion["热量插值与蓄力状态转换"]
    Motion --> Hud["准星全息组件"]
    Ammo --> Hud
```

- 手持武器与当前载具炮位分别取样。TaCZ 热量从同一物品栈的热量组件和枪包声明的最大值取得。卓越前线热量读取 `GunData.heat`，只有运行武器属性声明实际发热时才启用。有限弹匣和实际换弹数据继续来自已接入的宿主适配器。
- 卓越前线手持蓄力读取已认领当前武器的宿主射击进度、射击延迟门槛，以及开火后是否清空进度的武器属性。真实发射造成的热量增长可确认释放。载具射线蓄力使用宿主同步的比例，满蓄力后的实际能量消耗用于确认释放。没有证据的下降走取消动画。宿主将 `GunData.charge` 用于补充电池，该字段没有接入射击蓄力 HUD。
- `WeaponEffectSources` 对每个缺失通道接受首个可信扩展，来源标识只用于诊断，能力由数据决定。适配器抛出运行时错误或链接错误时隔离该提供方。武器和炮位切换清除视觉状态。
- 环形热量缓存恰好 100 组方向。每条几何线都在同一批 GUI 顶点中提交。小数部分通过径向线长呈现。蓄力满值由原始快照决定，动画仅改变布局、光线、拖尾和撤回时间。
- `ReconCameraRenderer` 只读取机械鸟的眼位、朝向及其加载区块。它以固定相机画幅提供 FBO 纹理和同帧标记。`FeedViewport` 一起映射纹理 UV 和标记坐标，`ReconPanelProjection` 再以同一三维平面投影画面、边框、准星、标记和文字。
- `ReconPlacement` 在屏幕安全范围内为摄像窗评分，先试右上区域的小位移，再考虑缩小与其他候选位置。普通遮挡连续命中才触发，准星、瞄具与锁定情报有较高优先级。画面转角使用独立惯性及阻尼回位。`HudReservations` 可注册实际第三方 HUD 区域。
- 挂载炮口、投射物重力和阻力分别由 `MovingPlatformPhysics`、`BallisticPredictor` 与 `PhysicsEnvironmentAdapter` 读取。如果实际发射规律没有声明速度继承，视觉惯性不会写回发射参数。投射物、骨骼、载具、宿主火控和渲染通道仍分别由既有适配器观察。

## 自适应小窗、瞄具策略和生存配方

```mermaid
flowchart TD
    Source["布局位置、避让和惯性"] --> Plane["ReconPanelProjection 屏幕归一化透视"]
    Plane --> Draw["同一空间平面上的录像纹理、角框和命中"]
    Optics["望远镜或可选适配器"] --> Policy["OpticHud / OpticPolicy"]
    Policy --> Draw
    Policy --> Layers["模块过滤、可视区域与专注恢复"]
    Recipe["WorkbenchRecipe / CraftingGridMixin"] --> Server["服务端工作台匹配"]
    Server --> Sync["同步给原版配方书和配方工具"]
    Sync --> Audit["RecipeConflicts 数据包重载检查"]
```

`ReconPanelProjection` 使用实际屏幕横坐标，在中轴两侧连续计算水平偏转、俯仰、滚转和深度。角色运动与机械鸟运动的视觉反馈都叠加在投影平面，离屏相机仍使用机械鸟自己的眼位和朝向。平面旋转不反转纹理坐标。文字、识别标记和交互命中沿用该平面的投影或逆投影。

`OpticHud` 在客户端汇集实体、视角、座位、使用状态与已观察的镜片几何。`OpticPolicy` 提供专注分类及局部遮挡矩形的补集。局部光学遮挡使用宿主几何包围框和 GPU GUI 裁切。全屏专注在遮罩出现时让出绘制像素，退出时普通全息层恢复透明度。机械鸟观看租约和持久任务继续独立运行。没有安全有效镜内范围时保留宿主火控，省略 AR 精确辅助。普通世界深度仍与小窗隔离。

`WorkbenchRecipe` 复用原版有序形状、网络编码和配方书分类。`CraftingGridMixin` 仅在当前合成输入保留裁切前宽高，服务端匹配以及配方书都要求至少 3×3。独立的 `RecipeConflicts` 在数据同步或重载后核对形状、镜像与无序配方的材料交集。

## v0.20.7 飞行、存档与地图

```mermaid
flowchart TD
    Input["右键或指令盘"] --> Use["ReconBirdItem.use"]
    Use --> Flight["实体飞行状态与任务"]
    Flight --> Nav["NavigationModule 局部路径与范围"]
    Nav --> Safe["原版方块／实体碰撞 · DynamicStructures"]
    Flight --> Store["区块实体 NBT 模块"]
    Flight --> Sync["服务端实体同步时序"]
    Sync --> Atlas["本地可见地表和轨迹 · MapAtlas"]
    Atlas --> View["同一三维投影 · 地形、路线及命中"]
    Atlas --> IO["不可变缓存快照 · MapStore"]
```

```mermaid
stateDiagram-v2
    [*] --> Stowed
    Stowed --> Throwing: 校验成功并生成实体
    Throwing --> Orbit: 离手后爬升
    Throwing --> Hold: 受阻待命
    Orbit --> Task: 导航或遥控
    Orbit --> Hold: 空间不足
    Hold --> Orbit: 重新发现安全方向
    Task --> Perched: 召回并确认实际肩位
    Orbit --> Perched: 召回并确认实际肩位
    Perched --> Restore: 保存后重新加载
    Restore --> Perched: 同维度主人及空间有效
    Restore --> Hold: 安全窗口到期
    Hold --> Stowed: 近距离回收且入包成功
    Perched --> Stowed: 近距离回收且入包成功
```

存档恢复在同一个区块实体上完成。停肩暂缓恢复重力并等待可用主人，之后按距离、维度和可用空间恢复附着。设备目录仅记录身份索引。网络频道版本为 `fusion-3`，投掷仍使用原生交互，复杂任务复用已有 `BirdRequest` 限频、序列号以及域内所有权检查。

图集按存档路径或联机地址、玩家 UUID、维度分文件。每格为 4×4 方块的表面采样，额外记录发现来源及材质类型。玩家和机械鸟以限频射线打开图层。标记只来自实际加载且可见的实体。绘制和拾取共用 `HologramProjection`，缓存异步线程仅 I/O，损坏格式默认不覆盖。单点导航独立校验，多点路线继续使用基线巡逻协议。

```mermaid
flowchart TD
    Sources["宿主原生实体、武器、瞄具、载具"] --> Ext["可选适配接口"]
    Ext --> Rel["EntityRelations · 队伍或所有者"]
    Ext --> Dyn["DynamicStructures · 世界碰撞范围"]
    Ext --> Old["既有 TaCZ、卓越前线、YSM 和物理通道"]
    Rel --> Signals["扫描、识别颜色、地图标记和锁定限制"]
    Dyn --> Terrain["飞行碰撞与实时动态标记"]
```

## 第 34 阶段的地表与渲染

```mermaid
flowchart TD
  A["客户端可见性采样"] --> B["16×16 分块图集"]
  B --> C["ARMP v1 读入 / v2 顺序写盘"]
  B --> D["不可变区块快照"]
  D --> E["后台五级几何缓存"]
  E --> F["投影视区、边界接缝及拾取"]
  F --> G["地图顶点缓冲"]
  H["帧耗时、摄像头负载、网格积压"] --> I["智能预算"]
  I --> F
  I --> J["已授权机械鸟摄像头"]
  J --> G
```

原始图集的 `MapGrid` 以 Minecraft 区块边界组织，分别存历史样本和现代地表。几何修订只由可见表面变化触发，记录更新时间单独影响保存。工作线程的 `MapMeshes` 不持有世界、实体、区块或 GPU。客户端保留当前画面的顶点缓冲，以及用于射线拾取的地表四边形。摄像头的纹理和地图共用性能级别，各自拥有绘制和权限入口。

```mermaid
flowchart TD
  A["投掷 / 自动起飞"] --> B["普通盘旋"]
  B --> C["缩小半径 / 改变高度"]
  C --> D["安全悬停"]
  C --> B
  D --> C
  B --> E["跟随 / 巡航 / 返航"]
  E --> F["肩部停靠或降落"]
```

飞行目标由服务端命令校验，碰撞体扫掠经已加载区块、原版形状和可选移动结构检查。Create 适配器仅在宿主存在时以公开反射接口获取变换及简化碰撞体。TaCZ、卓越前线、YSM、车万女仆各沿用其兼容入口。附加摄像头独立渲染原版世界和已安装实体，同一帧恢复主摄像头的投影、视口和目标引用。

## v0.20.9 摄像头识别

```mermaid
flowchart TD
  P["鸟摄像机投影"] --> V["视线与可见范围"]
  V --> R["服务端关系校验"]
  V --> T["按 UUID 缓存"]
  R --> T
  T --> S["扫描、警戒、确认"]
  S --> F["全屏、窗口、地图画中画"]
```

地图的单方块探索记录继续异步生成五级 LOD 网格。画质预算现在计入识别计算和边框绘制耗时，地图与窗口各保留一个可复用的离屏缓冲。独立报告说明数据与实机覆盖范围。
