# v0.11.1 基础飞行控制（中文开发说明）

- `FlightStateMachine`：只管理合法状态和状态持续 Tick，不直接处理物理。
- `FlightMotionController`：每 Tick 在服务端更新速度，实体位置由 Minecraft 原版移动/碰撞系统推进，不传送。
- `FlightModule`：组合两者，负责状态切换、NBT 保存和服务端调用。

## 当前限制

1. 当前没有任何物品或网络指令主动触发 `requestState(TAKING_OFF)`；需要后续交互模块接入，因此尚不能声称玩家可实际放飞。
2. 没有导航、避障、返航、自动目标跟踪，也没有实体飞行属性或模型动画同步。
3. `setNoGravity(true)` 在空中状态使用，落地/停靠恢复；存档重新加载、死亡及特殊卸载路径需要实机验证。
4. Minecraft 原版实体 AI 与重力/阻尼行为可能影响速度，需要 NeoForge 环境编译和实机调参。
5. G02 继续保留，直至真实游戏验证通过。

## 开发者修改指南

飞行速度/阻尼调整 `FlightMotionController` 的常量；状态转换调整 `FlightStateMachine`；导航目标不要写入 `FlightMotionController`，应由独立导航模块通过受控接口传入。
