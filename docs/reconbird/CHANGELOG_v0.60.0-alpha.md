# v0.60.0-alpha 源码开发与静态检查

基线：ARReconBird_v0.59.0-alpha_Source_UNVERIFIED.zip，SHA-256：f9798b1ea5f0ddca4468bc86294ea24765517d0decfe7ec2ed5b49d059260c3c

## 代码变更
1. BirdCommandService.authorized 统一增加主人与机械鸟最大 128 格距离校验，覆盖 follow、flyTo、patrol、returnHome、setHome、recall、stop；不修改原有维度、存活、主人校验。
2. AutoTargetTracker.tick 在读取服务端玩家列表前加入 server 空值保护，避免特殊生命周期阶段空指针。
3. 项目版本更新到 0.60.0-alpha。

## 验证边界
仅静态断言、文件对比及 ZIP CRC 检查；未执行 NeoForge 完整构建、客户端/服务端启动或多人联机实测。没有生成新版 JAR。
多人状态广播、重连自动恢复、跨维度回归测试仍未实现。
