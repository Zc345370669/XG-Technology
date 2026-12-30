# CP8 · v0.22.1-survey-alpha

## CP8 同版修订
- Trail 的自动模式在地表脱困时采用与露天探测一致的混合通行快照。普通自动导航仅在两端都有水时选择纯游泳，显式模式独立。失败路段清除后由 FieldGuide 重查连通性。历史轨迹与尚未到达的候选分开。
- Findings 每次收到新授权时只排序偏移量。按距离处理已抵达且已加载的格，每刻最多 180 个深层候选，深度由服务端授权确定。扫描不是区块加载请求。
- GateSlice 把门面换到顶点所在空间，以专用投影材质的 UV2 传递有符号距离。UV1 仍承载放电等状态。Shader 不可用时让宿主绘制继续走回退路径。裁切不改变攻击判定。
- 科技页使用双目镜真实烘焙子件。按确认的升级类别侧移展示相关组件，参数校准不创建或消耗零件物品。手持沙盘单独划分投影头、滑轨与镜片。实体方块模型和碰撞不变。

Descent 分步取样已加载区块，SurfaceSweep 接管地表推进半径，ScanWorld 按同一时钟回显。光学前缘不授予资源数据。CombatEvents 依服务端实际扣除生命值统计。仅当任务弹体仍登记、对象相同且有效时才允许回查操作者，视觉层不会补发攻击。科技终端仅在成功修订及实际升档后播放校准。

本次验收记录（历史交付包）

---

## 以下为历史记录，保留原版次含义

## 第 42 阶段 CP7 · 内部验收

服务器审批扫描起点和半径。SurfaceSweep.visibleRadius 取传播进度和已处理地表半径的较小值。Descent 在客户端限量预采样，road.fsh 用固定方位噪声控制波形，ScanWorld 只在已有地表面上绘制回波。Findings 沿同一触地时序读取已授权目标。普通目视识别仍可提前发现裸露矿石。

伤害在服务器 LivingDamageEvent.Pre/Post 配对，按观察者、目标和类型累计。信号共用每人每刻 20 个发送名额，队列总上限 4096 项。延期发送再次检查追踪、视线和维度。客户端 ImpactLedger 按 UUID 保存最多 96 个条目，每个条目最多四个弹字和一个累计值。该显示不用于结算奖励。

---

## CP6 · 内部测试

服务端在伤害前后读取生命值，按观察者、目标与标志合并并在刻末发送。类别保留低三位，8 为他人，16 爆炸，32 投射，64 火焰，128 外部实体。包长不变，双方须同版。客户端以实体 UUID 隔离累计值，按本机时间插值。机头参考使用同一骨架和同步姿态，摄像机偏角不参与水平控制。

---

# CP5 客户端与服务端

- KeyboardHandler 在屏幕消费键后可能提前返回。RadialMenu 把重绑的转盘键交回带动作类型的 InputEvent.Key，只处理 PRESS。二级历史保存在单次 Screen 内，ROOT5 单独保存布局。
- 接管时 BirdCameraView 提交三个轴、目标偏航和俯仰、加速及制动。RemoteControlPayload 校验有限数和输入范围。RemoteFlightController 校验归属、观察、通信和电量，先转向再把轴变换到世界空间。取消后恢复已有任务。FlightMotionController 不向接管中的机体追加巡航升力。
- BirdLensRig 以游戏帧间隔平滑跟随，中心与近裁面四角缩臂。收翼用服务器游戏刻同步，同一实体完成收纳。AvianPlating 在原骨架头、肩、肘、翼尖及尾部局部坐标放样。每次绘制复用正弦表，远处降低截面边数。
- Descent 按方位缓存三列高度，每刻最多 96 条射线。两个径向带面和外缘光幕在同一批次内绘制。road.fsh 按 Style.w 区分上空扫描与各路线，使用固定方位或弧长。地表传播和矿石授权仍来自原 SurfaceSweep。地形极陡处可能出现窄长过渡面。
- FieldGuide 依次验证连续足迹，坐标差平方超过 20 即停止使用该段。每段目标继续交给原 Trail 碰撞搜索。队列淘汰同时结束 Future，避免轮询无返回值的任务。TableScene 与 Controls 对几何和射线点击使用相同剖切条件。
- 新音效仅服务于客户端反馈。OpticAudio 按事件限流，扫描沿用雷达音量，收翼与展开从实体位置播放。

---

以下保留各阶段的历史记录。操作方式以本页顶部和当前玩家手册为准。

# 第 42 阶段 CP4 · 地图、导航与扫描

## 数据边界

地图在客户端通过 MapAtlas 按世界、维度与用户定位个人目录。TableScene 在客户端更新 Desk 视图、Trail 和 FieldGuide。服务器对设备控制与扫描申请分别授权。无远端世界读取接口。地形显示仍由 Relief 分片处理，书签保存个人剖切厚度，实时标记只绑定当前会话。客户端不为沙盘再造一个世界。

## 路径与几何

1. 客户端主线程每次最多处理 4800 个单元，约每 128 个检查 1.35 毫秒软预算。触及上限留到下一次。危险、未加载或取形失败处禁止通行。快照带有玩家或坐骑宽高、碰撞盒、水和攀爬标签及已知敌对目标。
2. 单个有界工作队列在半格图上用加权启发式查找目标段。没有入口时，局部多终点搜索按已走代价扩展。候选出口必须具备支撑、净空、可见天空和可走连接。回到客户端再确认目标，并走普通导航管线。已知足迹用于提供候选点，不能绕过当前碰撞复核。
3. 同层拐角平滑要通过身体扫掠校验。爬梯口先升到顶再跨出。Road 以横向法线构造八条横向分带，左右独立探测净空和支撑，转角内侧限制宽度。纵向坐标是路径累计距离，分段后箭头相位保持连续。
4. 分段 VBO 在渲染线程按可见性与预算上传。每次重规划最多留一条淡出的旧路。相同截面可复用，变化时仍可能整条替换。road.fsh 计算箭头、双边、纹理、透明度及距离衰减，着色器不可用时保留基础带面。路线与资源提示使用世界深度测试，不接管方块交互。

## 扫描与资源

PulseNetwork 通过服务端射线、距离和权限校验返回 pulse_reply_cp4。额外扫描深度默认零。Descent 每次扫描保留三个固定方位剖面，每环 192 个采样点，每刻最多 96 条垂直射线。空中半径不超过 8.5 格。TerrainFront 仍负责真实表面连通传播。环形几何复用 shader 的独立分支，不需要额外资源包。

Findings 将普通 LOS、当前图传可见方向、表面传播和服务器批准的额外深度分开处理。每四刻复核资源索引并按同 ID 六邻接聚合。方块缓存上限 384，掉落物最多 96，缓存不是世界的完整快照。GuideInk 按轮廓形状的包围盒分面绘制，文字通常最多三组，脱困时让位。此层目前仍有每帧组装开销。

## 存档与清理

route.v1 记录导航模式与排队目标。explore.v1 记录至多 4096 个脚印、各 48 个入口和安全点、24 条扫描摘要以及基地等位置。两个文件分开写入，不能视为跨文件事务。读写按客户端目录隔离，临时文件优先原子移动。设备书签与历史地表是另一路数据。换世界时取消路径任务、清空索引并释放路面缓存。关闭个人图层不会改变世界或设备授权。细节见 [模块索引](MODULES.md)。

---

以下为历史版本资料，操作和构建说明以 CP4 章节为准。

# 第 40 阶段 · 投影武装

```mermaid
flowchart TD
    Controls["K 选区 · F8 · 机械鸟图传"] --> Rules["服务端权限与区域校验"]
    Rules --> Plan["有界随机批次与任务生命周期"]
    Plan --> Launch["原版发射适配器"]
    Plan --> Sync["任务快照"]
    Sync --> Renderer["三维投影 · 局部干扰着色器"]
```

服务端和客户端通过 `ArsenalPlan.Unit` 共享枪包资源 ID、进场时刻、持续时间和姿态曲线。`ArsenalMissions` 仅在服务端线程创建弹丸。`ProjectionAdapter` 管理可经宿主索引解析的发射能力。`ArsenalMissions` 统一验证弹丸归属、数量、加入世界和清理。`ArsenalPermission` 提供保护区否决事件。`ArsenalRenderer` 复用宿主模型、纹理和可用的骨骼动画，单独绘制光轨及干扰。局部折射采样复用的场景颜色副本，按窗口分辨率和画质管理。

# 第 39 阶段 Checkpoint(11)

```mermaid
flowchart TD
  UI["图传输入与 F8"] --> Lease["服务端控制租约"]
  Lease --> Motion["飞行与安全避障"]
  AI["巡逻队列、跟随与返航"] --> Motion
  AI --> State["实体遥测"]
  Lease --> State
  State --> Feedback["图传、地图及设备指令"]
```

遥控租约暂停自动模块的飞行目标更新。退出租约后重新采样局部路线，保留目标、用户航点、当前索引及停留时长。观察会话只处理视角权限。有限航线、循环巡逻、跟随和返航继续复用同一组飞行模块，实体存档保存航线与自主参数。

`HologramChrome` 提供标题按钮命中、视口夹紧与短时提示。背包观察和 Alt 交互共用 `ProjectedIngredients`，两种状态仍沿用 `BackpackCanvas`。仓储继续嵌在个人背包框中。科技终端用同一三维平面绘制与反投影命中，并单独保存窗口位姿。F8 指令栏的行高与滚动命中来自本地化文本，地图本身沿用 CP10 的地形投影。

# 第 37 阶段架构更新

```mermaid
flowchart TD
  Columns[已探索地图栏] --> Chunks[异步区块网格]
  Chunks --> Projection[同一组地表和格线坐标]
  Clock[帧时间与任务预算] --> Projection
  Clock --> Capture[实时图传调度]
  Inventory[服务端库存及修订] --> Menu[原版槽协议]
  Inventory --> Observation[变更时观察快照]
  Worn[佩戴与所有权] --> Commands[机械鸟指令与持续会话]
```

地图 GPU 顶点缓冲仍由当前客户端渲染线程创建、更新及关闭。工作线程仅接触区块冻结副本。基础采样仍存储 1×1 数据，呈现继续选择五级 LOD。摄像头保留独立实时渲染器及分场景可复用帧缓冲，图传频率随实测 CPU 时间变化。

HUD 缓存保存最近实际求解的区域矩形及屏幕尺寸。全息惯性、位移插值与射击数字动画独立推进。库存收藏由玩家附件持久化，服务端从已验证的原生菜单槽确认收藏目标。自动整理按稳定槽号判定收藏并回写。观察模式只读数据并监听修订。

本阶段沿用 V36 注册表、配方、模型、材质、动画和许可证。XG HoloCraft、XG Storage、XG Navigation、XG Tactical 保持后续规划。

## 第 39 阶段：智能仓储与统一库存

```text
BackpackScreen
  +-- WarehousePanel (客户端快照/搜索/网络树/虚拟网格)
  |        |
  |        +-- WarehouseNetwork.Request (服务端验证意图)
  |                 |
  |                 v
  +-- WarehouseService (权限/距离/维度/加载/真实容器事务)
           |
           +-- WarehouseStore (SavedData: 网络/绑定/权限/审计)
           +-- Container / IItemHandler (真实物品，不复制)
```

- `TechRules` 是经验消耗和容量表的纯数据来源，`PlayerTech` 负责玩家档案与服务端扣经验。
- `CraftInventory` 先规划本地库存；`WarehouseCraftBridge` 只在本地不足时调用在线仓储，再回到原规划器扣料。
- `CraftFlip` 是 2×2/3×3 唯一翻转控制器。
- `HudStyle` 影响 `HologramRenderer.surface` 的装饰边框；`GravityMode` 影响 `BallisticPredictor` 的受力解析。
- F8 地图右侧面板由 `HologramMapScreen.PanelAction` 按选中对象生成，不再常驻 26 个按钮。


## 第 38 阶段全息合成

```mermaid
flowchart LR
    A["全息背包"] --> B["工作台会话"]
    B --> C["库存计划"]
    C --> D["原版结果槽"]
    E["JEI / EMI"] --> B
```

详见 [HoloCraft 架构](HOLOCRAFT_ARCHITECTURE.md)。游戏规则配置位于逻辑服务端，客户端动效配置独立。弹药布局接收主数字与下排当前展开比例，避让以整组占用为输入。

## 第 39 阶段 Work 增量

```text
CoreNetwork (fusion-11)
    |
    +-- WarehouseNetwork --> WarehouseService --> WarehouseStore (SavedData v2)
    |                            |
    |                            +-- ContainerIdentity --> 原版区块实体 UUID / 双箱拓扑
    |                            +-- InventoryTransaction --> 玩家 / 原版库存 / 支持的库存适配
    |
    +-- HoloCraftNetwork --> CraftInventory --> WarehouseCraftBridge
    |                             +-------------> 同一库存事务 / BackpackMenu
    |
    +-- PlayerTech --> TechTerminal (双列 —/+ 界面)
    +-- ReconBird --> HologramMapScreen (显示与命中共用行坐标)
客户端 BallisticPredictor --> 受力适配器 --> Endless Gravity 公开 API（可选）
```

仓储查询、规划、写入与回复在服务端游戏线程执行。先校验已有连接、会话、佩戴、维度、通信距离、角色、区块与容器身份，随后按真实物品组件规划。提交前逐槽比对原快照。写入期间禁止重入，并对每次写入及撤销进行复核。网络只传输视图和意图。仓储客户端使用语言键或服务端允许的自定义名称。

## 第 39 阶段续作数据路径

```text
CoreNetwork (fusion-11)
    |-- PlayerTech --> TechLedger / NeoForge player attachment
    |-- PulseNetwork --> loaded-world ray --> SurfaceSweep --> Targets --> MapAtlas
    |-- WarehouseNetwork --> WarehouseService / existing inventory journal
    |-- HoloCraftNetwork --> BackpackMenu --> vanilla ResultSlot
client BackpackScreen --> four pages sharing one BackpackMenu
client BackpackCanvas --> CraftFlip + CraftBlockProjection --> SpatialPlane
client ProjectionSettings --> HudStyle choice --> same geometry and input
```

界面持有视觉页、当前皮肤和真实菜单快照。服务端持有物品槽、仓储绑定权限、TP 账本及扫描授权。立体旋转只改变相机投影，不改变配方。投影层按前后两面和侧壁映射。


## 第 39 阶段续作的渲染与权限路径

```mermaid
flowchart TD
  Input["背包键与 Alt"] --> Observe["SpaceBackpack 观察态"]
  Input --> Menu["BackpackMenu 服务端容器"]
  Observe --> Canvas["BackpackCanvas 空间布局"]
  Menu --> Canvas
  Canvas --> Panel["个人背包面与仓储子页"]
  Panel --> Warehouse["WarehouseService 主线程事务"]
  Warehouse --> Ledger["WarehouseStore 容器授权与 UTC 额度"]
  Flight["OwnerFollowModule 跟随目标"] --> Gimbal["BirdLensRig 三轴云台"]
  Gimbal --> Link["全屏与实时侦察窗"]
```

- `BackpackCanvas` 的储物内容回调复用当前帧 `Placement`。鼠标交互首先使用面板命中顺序，再逆变换到相同的局部坐标。切换只替换储物格绘制，实体装备、角色预览、翻转工作台及菜单光标继续由原实例处理。
- `BirdLensRig` 从插值实体姿态更新镜头，独立滤波俯仰、偏航和侧倾。默认和完全稳定模式使用原模型光轴的静止锚点。沉浸式、自定义模式可恢复一定程度的骨骼运动。自由观察在云台之后叠加。
- `TaczAmmoHud` 按帧记录数字和信息的提交状态。`TaczGunHudMixin` 仅绑定已核对的 TaCZ 1.2.0 原生数字、分隔线及图标调用点。热量、命中、枪械模型和弹丸仍走原有入口。
- `YsmEyeMount` 对支持的 YSM 构建读取真实模型双眼支点。经距离及位置校验后计算头骨局部偏移，已保存的手动档案优先。缺少相应数据则使用 YSM 原头骨及已有手动校准。
- `WarehouseAllowance` 的日额度按网络、成员 UUID 和 UTC 日标记存放。运行时先校验实际可用容器、额度和菜单状态，再提交真实槽位编辑，仅为成功转出的数量记账。应把容器存档、玩家数据、仓储 SavedData 一并备份。

## 第 39 阶段仓储增量

`WarehousePanel` 在原 E 背包的仓储框内提交意图。`WarehouseNetwork` 校验菜单、维度、请求序号和会话，协议使用 `fusion-11`。`WarehouseService` 继续使用统一的通信范围、容器指纹和服务端权限。批量请求逐项验证，用一次快照返回结果。物流只调度显式启用的动作，以有界轮转预算读取实际容器。

合成预览图和实际取出分离。`CraftReservations` 在同步库存提交时才锁定真实绑定槽位。`InventoryTransaction` 在同一主线程复核双方快照并逐槽提交，普通写入失败反向恢复已改动槽位。`WarehouseRecovery` 在触碰库存前确保存在磁盘标记。关档保存正常才清除，异常重启会禁用仓储写入。详见仓储使用指南的管理员审查流程。

`SurveyProfile` 读取现有导航科技等级，用缓存过的径向位置序列增加有界测绘预算。`MapAtlas` 继续只采集客户端已加载且射线可见的真实表面；不同点数方案共用原有地图缓存格式。


## 统一读数与适配边界

客户端 TaCZ、载具和机械鸟的读数按世界、玩家、游戏刻及对象身份失效。临时的空读数也保留到本刻结束。精确版本通过 OptionalHosts 核对，宿主只有在具体替代 HUD 提交后才让出绘制。`ReconContacts` 仅解析客户端已加载的实体，视口的可见性和服务端关系权限由现有模块各自检查。

仓储快照与库存事务复用同一容器探测。快照响应保存当前授权视图，事务提交始终重新核对容器、角色与占用槽位。JEI 和 EMI 均走现有全息合成服务端请求。
