# v0.22.0 状态机一致性修复

- 修复 HOVERING -> PERCHED 不可达问题，使召回模块可以真正调用肩部附着。
- 已停靠时召回不重复启动导航；附着前验证玩家存活和非旁观模式。
- 修订过时的实体与物品注释，增加 ShoulderPerchStateTest 回归测试。
- 验证范围：纯 Java 状态机测试；未完成 NeoForge 编译或 Minecraft 实机测试。
