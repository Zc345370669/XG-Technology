# 飞行状态机开发说明
本文记录历史版本。当前阶段说明见 CHANGELOG_v0.25.0.md 与 ANIMATION_INTEGRATION.md。

状态：GROUNDED 地面待命、TAKING_OFF 起飞、FLYING 飞行、GLIDING 滑翔、HOVERING 悬停、LANDING 降落、PERCHED 肩膀停靠。

- `FlightStateMachine` 是不依赖 Minecraft 的纯状态逻辑，非法跳转返回 false。
- `FlightModule` 是 NeoForge 实体服务端桥接模块，存储状态和停留 Tick。
- `FlightModule.requestState` 不进行权限检查，不得直接绑定客户端网络包；必须先由服务端权限层校验。
- 当前只完成状态框架，实际运动控制、部署、肩膀附着、动画同步、多人同步仍待实现。
- 重新加载时恢复保存状态，不自动执行起飞/落地动作；后续需要加入恢复安全策略。
