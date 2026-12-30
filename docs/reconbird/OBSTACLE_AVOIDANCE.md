# v0.11.3 局部避障开发说明

- `NavigationModule` 持有最终目标 `target` 与临时绕行点 `waypoint`。
- 服务端每 5 Tick 最多进行一次候选方向射线检测。探测顺序为上、左、右、下。
- 使用 Minecraft 方块碰撞射线（`ClipContext.Block.COLLIDER`），不忽略实体碰撞。
- `FlightMotionController` 读取 `steeringTarget()`，不修改真实目的地。
- 绕行点不持久化，重新加载后重新探测。
- **限制**：局部贪心避障可能卡在墙角、复杂地形或封闭空间；未实现 A*、体积碰撞采样、动态实体避让、巡逻和返航。
- **验证**：仅源码静态检查及 ZIP 完整性检查；未通过 NeoForge 编译或游戏实测。
