# v0.15.0 主人召回与交互整合

## 新增
- 主人潜行右键：从返航点指令改为召回到主人附近；原返航指令仍保留在 BirdCommandService.returnHome API。
- OwnerRecallModule：服务端每 5 Tick 刷新目标；靠近 2.2 格结束任务；90 秒超时；离线、跨维度、超远自动取消。
- 使用原有飞行、导航与避障模块，移动不瞬移；召回优先于巡逻与跟随。
- 添加双语操作提示和中文模块注释。

## 未实现
- 机械鸟实际附着肩膀、投掷部署、实体回收为物品、客户端模型动作同步。
- 未执行完整 NeoForge 构建与 Minecraft 实机验证；不能视为可用正式版本。

## 开发者扩展
- `OwnerRecallModule` 只负责接近主人，肩膀附着应由独立的 `PerchModule` 实现。
- 后续若接入网络指令，统一经过 `BirdCommandService` 的主人权限校验。
