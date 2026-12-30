# 第 42 阶段 CP10 · 内部版

武装生命周期与客户端复位见 ArsenalMissions、ArsenalClient 和 ArsenalRenderer。升级交互见 TechTerminal、PlayerTech。机械鸟见 EnergyModule、FlightModule。地表脱困见 Trail 和 FieldGuide。

[CP10 记录与验收限制](CP10.md)

---

# 第 42 阶段 CP9 · 内部版

服务端记账见 combat/CombatTotals，累计动画见 combat/CounterMotion 与 ImpactLedger，扫描表现见 scan/DataIngress，出口验证见 sandbox/FieldGuide 与 Trail。

[中断恢复](CP9.md) · 验收范围与限制（历史交付包）

---

## 历史记录

# CP8 · v0.22.1-survey-alpha

## 本次跟踪入口
相对 src/main/java/dev/arglasses，穿门由 arsenal/client/ArsenalRenderer、GateSlice 与 ProjectionMaterial 协调。scan/Descent 和 sandbox/Findings 分别负责波面与矿物发现。sandbox/Trail 和 FieldGuide 处理封堵恢复。ui/OpticBench、TechTerminal、DeviceGrip 与 reconbird/client/ReconBirdItemRenderer 负责手持和升级视觉。回收提交校验位于 reconbird/entity/ReconBirdEntity。对应资源见 src/main/resources/assets/arglasses 下的 shaders/core、models/item 和 font。

源码根 src/main/java/dev/arglasses。ui/OpticBench 和 ui/Calibration 控制双目镜架与佩戴，client/mixin/OpticalGrip 负责本地姿态，ui/OpticText 给科技终端提供局部字库。扫描见 scan/Descent，投影见 arsenal/client/Rift 与 DigitalDissolve，出口判定见 sandbox/FieldGuide。可选工具 tools/bench_glyphs.py 需要 Noto Sans CJK Regular TTC 和 Pillow，tools/optic_latch.py 使用 NumPy 和 FFmpeg。已附生成结果。

本次验收记录（历史交付包）

---

## 以下为历史记录，保留原版次含义

## 第 42 阶段 CP7 · 内部验收

以下路径相对 src/main/java/dev/arglasses。

|入口|用途|
|---|---|
|scan/Descent、scan/ScanWorld、sandbox/Findings|下降波前、贴面回波、资源采样|
|arsenal/client/Rift、combat/CombatEvents、combat/ImpactLedger|裂隙、伤害归属及显示|
|reconbird/client/FlightSight、AvianPlating|飞行仪表、翼片及尾翼关节|
|ui/DeviceGrip、Calibration、OpticBench|右手或左手持握、穿戴和拆装展示|
|sandbox/FieldGuide、Trail、Road|出口验证、碰撞快照与导航横截面|

GLSL 位于 src/main/resources/assets/arglasses/shaders/core。

---

## CP6 · 内部测试

src/main/java/dev/arglasses 下，scan/Descent 生成波前，sandbox/GuideInk 使用 Relief 的模型面，arsenal/client/Rift 生成空间门，combat/ImpactLedger 处理累计，reconbird/client/FlightSight 绘制飞行标记，client/camera/BirdLensRig 处理镜头，ui/OpticBench 处理分件预览。资源在 assets/arglasses 下的 shaders/core、textures/gui 与 sounds。

---

# CP5 新增与修改入口

Java 路径相对于 src/main/java/dev/arglasses。资源相对于 src/main/resources/assets/arglasses。

|模块|入口|
|---|---|
|指令盘与佩戴|ui/RadialMenu.java、ui/Calibration.java、equipment/GlassesRenderLayer.java、textures/gui/vector|
|升级与声音|ui/TechTerminal.java、ui/OpticAudio.java、sounds.json、sounds/optic、sounds/radar|
|机械结构|reconbird/client/AvianPlating.java、ReconBirdModel.java、ReconBirdItemRenderer.java|
|飞行|reconbird/client/BirdCameraView.java、client/camera/BirdLensRig.java、reconbird/module/control/RemoteFlightController.java|
|扫描与导航|scan/Descent.java、sandbox/Trail.java、sandbox/Road.java、shaders/core/road.fsh|
|脱困与高亮|sandbox/FieldGuide.java、sandbox/GuideInk.java|
|剖切|sandbox/Controls.java、sandbox/TableScene.java、shaders/core/relief.fsh|

---

以下保留各阶段的历史记录。操作方式以本页顶部和当前玩家手册为准。

# CP4 模块索引

Java 相对路径从 `src/main/java/dev/arglasses` 起算。前端改动先检查同名资源及语言文件。

|系统|源码入口|边界|
|---|---|---|
|启动、注册、眼镜|ARGlassesMod、equipment/Equipment、GlassesNames|保留旧款 ID 迁移和模型|
|HUD、转盘|ui/ClientEvents、HologramInput、RadialMenu|快捷键和转盘分别注册，不要按历史文档硬编码默认键|
|地图、缓存|client/map/MapAtlas、MapStore|参与者和世界匹配且缓存可写才挂接路线存储|
|实体沙盘|sandbox/Desk、Controls、TableScene|设备为服务端状态，观察视图为个人状态|
|地形与剖面|sandbox/Relief、Archive、Bookmarks|实时细节与历史表面数据分开，截取高度不改变真实坐标|
|路面|sandbox/Trail、Road|碰撞快照、搜索、截面、分段上传、动画|
|脱困、航点、预警|sandbox/FieldGuide|记录足迹和候选位置，统一切换锁定任务与脱困任务|
|矿脉与掉落物|sandbox/Findings、GuideInk|已观测资源、六邻接聚合、警告层与文字避让|
|电子风暴|scan/PulseNetwork、Targets、SurfaceSweep、TerrainFront、Descent、ScanWorld|服务端校验、表面传播、垂直采样及渲染|
|机械鸟|reconbird/client/BirdCameraView、reconbird/module、client/camera/ReconWindow|沿用原控制和图传，探索系统只读取当前可用的鸟|
|科技和共享|upgrade、client/map、sandbox/Desk、warehouse|TP 账本、原有地图权限、设备权限和容器事务各自校验|
|外部适配|arsenal/game、arsenal/client、ui/ProjectedIngredients|延续既有可选适配，本轮未扩大武装范围|

资源位于 `src/main/resources/assets/arglasses`。道路与圆环共用 `shaders/core/road.{json,vsh,fsh}`。配方在 `src/main/resources/data/arglasses/recipe`。客户端自定义规则示例见 [配置](docs/CONFIGURATION.md)。
