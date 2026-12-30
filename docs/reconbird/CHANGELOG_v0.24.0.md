# AR Recon Bird v0.24.0-alpha

- 修复 PERCHED 存档恢复后飞行状态计时未归零的问题。
- 将五个纯 Java 回归测试加入 Gradle check 依赖链。
- 更新 FlightRestoreTest，检查 PERCHED 恢复时 ticksInState 为零。
- 未修改 v0.23.0 已有模型、材质、动画及其他模块。
- v0.24.0 未通过 NeoForge 完整构建，禁止作为可运行版本分发。
