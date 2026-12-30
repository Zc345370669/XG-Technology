# AR Recon Bird v0.34.0-alpha — 遥控输入隔离与视角修正

基线：v0.33.0-alpha。

## 实际源码变更
- MovementInputUpdateEvent 中在遥控期间清零本地玩家移动、跳跃、潜行输入；不修改按键本身，仍可发送机械鸟遥控意图。
- 遥控朝向读取当前摄像机实体的 yaw/pitch，而不是玩家本体的旧朝向。
- 进入遥控后尽快发送首帧输入。
- 服务端超时会话额外验证主人 UUID 一致性。

## 未验证事项
- 本阶段按要求没有完整 NeoForge/Gradle 构建、实机测试或新 JAR。
- MovementInputUpdateEvent 的 NeoForge 1.21.1 API 和触发顺序待编译确认。
- 只隔离移动/跳跃/潜行；攻击、交互和快捷栏尚未隔离。
- 镜头与服务器实体朝向的同步稳定性待实机验证。
