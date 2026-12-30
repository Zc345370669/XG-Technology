# v0.12.0 自主导航开发说明

## 已写入源码

- `PatrolReturnModule`：最多 16 个巡逻航点，循环巡逻、到点停留、返航、暂停、停止，NBT 保存。
- `OwnerFollowModule`：启用跟随时终止巡逻/返航；启动巡逻/返航时关闭跟随，避免互相覆盖目标。
- `ModuleRegistry`：注册自主任务模块。
- `FlightModule` + `NavigationModule`：仍然负责真实实体运动、目标及局部避障；任务模块不直接传送实体。

## 第三方调用入口

服务端权限验证后，通过 `bird.getBirdModules().require("patrol_return", PatrolReturnModule.class)` 获取模块。

- `setHome(bird)`：记录返航点。
- `startPatrol(bird, List<Vec3>)`：开始循环巡逻。
- `returnHome(bird)`：返航。
- `pause(bird)`：暂停任务。
- `stop(bird)`：停止任务。

**这些 API 尚未接入玩家物品或菜单。调用者必须校验所有权。**

## 已知限制

1. 仍是射线局部避障，不是 A* 全局寻路。
2. 未编译整个 NeoForge 工程，未完成游戏实机验证。
3. 返航点仅记录坐标；在同一实体所在维度内有效，尚未存储维度键。
4. 巡逻在卸载后恢复任务，但暂未保存停留倒计时。
5. 导航目标缺少明确的任务所有权标记；未来应采用目标令牌防止外部命令竞争。
