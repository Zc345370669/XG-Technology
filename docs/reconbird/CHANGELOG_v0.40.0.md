# AR Recon Bird v0.40.0-alpha — 轮盘指令服务端接线

基线：v0.39.0-alpha，原有源码与资源保留。

- 新增 WheelCommandPayload，并注册 playToServer 网络协议。
- 轮盘 FOLLOW / HOVER / RECALL 通过服务端已有 BirdCommandService 执行。
- 服务端重新核验实体、128 格距离、主人权限（由 BirdCommandService 实施），拒绝未知指令。
- PATROL 仍禁用：尚无可靠航点配置交互，避免发送无意义指令。
- RECON 与 TARGET 保留原有客户端处理方式。
- 保留六扇区全息动画；本阶段未将其升级为真实 3D 深度测试投影。

## 未验证
按用户要求暂不执行 Gradle/NeoForge 完整构建或 Minecraft 实机测试；未生成新版 JAR。HOVER 调用现有 stop() 语义，实际是否完全定点悬停需要游戏验证。客户端按键捕获、多人网络及动画表现同样待验证。
