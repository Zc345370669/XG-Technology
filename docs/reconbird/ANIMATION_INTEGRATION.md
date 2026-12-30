# v0.26.0 原始动画接入准备

客户端 `ReconBirdModel.setupAnim` 每帧重置骨骼姿态，再由 `BirdAnimationController.apply` 写入程序化动作。保留这一调用顺序。原始动画接入可沿用该控制器作为客户端入口，读取 `ReconBirdEntity.getVisualFlightState()`。服务端的 FlightState wire ID 应保持稳定。Blockbench 中的 22 个骨骼位于嵌套 `outliner`，`groups` 顶层数组为空。导出时按骨骼 UUID 对齐，运行时按层级路径查找 ModelPart。

| 服务端阶段 | 现有程序化姿态 | 候选原始动画 |
|---|---|---|
| GROUNDED | 折翼、头部微动 | `wings_fold` / `idle_scan` |
| TAKING_OFF | 快速拍翼 | `wings_unfold` / `takeoff` |
| FLYING | 巡航拍翼、翼尖延迟、尾部摆动 | `wing_flap` / `flight_bank_left` / `flight_bank_right` |
| GLIDING | 低幅翼动 | `flight_glide` |
| HOVERING | 快速悬停翼动 | `hover` |
| LANDING | 低幅减速拍翼 | `landing` |
| PERCHED | 复用折翼姿态 | `flight_to_perch` → `shoulder_perch_left` / `shoulder_perch_right`。离肩使用 `perch_to_takeoff` |

- 动作时间轴与姿态插值留在客户端；候选动画目前作为原始资产保存在 `assets/blockbench`。若左右姿态需要区分，新增独立的肩位同步字段并验证所有客户端的过渡时序。
- Blockbench 使用逐面 UV。运行时生成模型使用 Minecraft 方盒 UV 和翼面几何，需要逐面核对任意旋转、镜像、翅膀下表面与眼睛。资源引用校验只覆盖文件结构和 UV 数值范围，画面一致性待进游戏检查。
- 资源检查命令为 `python3 tools/verify_resources.py`（Python 3.11+）。
