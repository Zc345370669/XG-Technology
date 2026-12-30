# v0.11.0 飞行状态机基础

- 新增纯 Java `FlightState` 和 `FlightStateMachine`，定义七种状态及合法切换表。
- 将 `FlightModule` 从占位实现改为服务端状态驱动、落地修正、NBT 状态持久化。
- 保持飞行物理、导航、动画、权限指令接口解耦；尚未实现实际起飞和飞行。
- 单独运行纯 Java 状态机测试；未完成 NeoForge Gradle 构建和实机测试。
- G02 仍未完成，不能清除目标。
